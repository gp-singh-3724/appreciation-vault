/**
 * Run:  make web-test
 *
 * THE REGRESSION THIS FILE EXISTS FOR. The review screen once destroyed every
 * message the organizer had not read by 09:00 — not by deleting anything, but by
 * gating the organizer's authority on the COLLECTION's state instead of the
 * ITEM's reveal, so that a still-pending message became unreadable and
 * un-approvable by the only person allowed to approve it. The database was
 * already right (0008 §3 gates on the item, `t_item_reveal_late_approval`
 * delivers a late approval the instant it is made, and tests/05 TEST 16d proves
 * both). The bug lived entirely in `review/+page.server.ts`, which is why a SQL
 * test could not have caught it and why this file checks that route's source as
 * well as the rule it now calls.
 *
 * A lost message — possibly from someone who has since died — is the one
 * unforgivable failure in this product (docs/IDEA.md §6). This guard is cheap;
 * losing fifteen messages on a birthday is not.
 *
 * Two halves:
 *   1. the rule, exercised directly — a pending message in a REVEALED
 *      collection is still the organizer's to decide;
 *   2. three source assertions on the route and its page, for the parts of the
 *      bug that were never expressible as a function call: bodies stopping, the
 *      cards going read-only, and the refusal coming back.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import { reviewAuthority } from './review-authority.ts';

const here = dirname(fileURLToPath(import.meta.url));
const reviewDir = resolve(here, '..', '(signed-in)', 'c', '[collectionId]', 'review');
const serverPath = resolve(reviewDir, '+page.server.ts');
const pagePath = resolve(reviewDir, '+page.svelte');

const pending = { id: 'a', revealed: false };
const gone = { id: 'b', revealed: true };

/* ------------------------------------------------------------------------ */
/* 1. The rule                                                               */
/* ------------------------------------------------------------------------ */

/*
 * THE ONE THAT MATTERS. 09:00 has come, the collection says `revealed`, and a
 * message nobody read is still sitting there. It is still hers to send.
 */
test('the day having come does not end the organizer authority over a pending message', () => {
	assert.deepEqual(reviewAuthority([pending], 'a', 'revealed'), { decide: true });
});

test('and it is decidable in every other collection state too', () => {
	for (const state of ['draft', 'collecting', 'moderating', 'scheduled', 'cancelled']) {
		assert.deepEqual(
			reviewAuthority([pending], 'a', state),
			{ decide: true },
			`a pending message was refused while the collection was ${state}`
		);
	}
});

/*
 * The other side of the same line: authority ends at THIS message's reveal.
 * Rejecting a revealed item routes to `app.remove_item` — a permanent delete out
 * of the recipient's vault — so this refusal is not cosmetic.
 */
test('a message that has revealed is no longer the organizer’s, whatever the collection says', () => {
	assert.deepEqual(reviewAuthority([gone], 'b', 'revealed'), {
		decide: false,
		status: 409,
		problem: 'already_revealed'
	});
	assert.deepEqual(reviewAuthority([gone], 'b', 'moderating'), {
		decide: false,
		status: 400,
		problem: 'refused'
	});
});

/*
 * Membership is part of the rule: `moderate_item` authorises against the item's
 * own collection, not the one in the URL.
 */
test('an id that is not one of this collection’s messages is refused', () => {
	assert.deepEqual(reviewAuthority([pending], 'somewhere-else', 'moderating'), {
		decide: false,
		status: 400,
		problem: 'refused'
	});
	assert.deepEqual(reviewAuthority([], 'a', 'collecting'), {
		decide: false,
		status: 400,
		problem: 'refused'
	});
});

/* The collection's state reaches the wording of a refusal and nothing else. */
test('the collection state changes only how a refusal is worded', () => {
	const everyState = ['draft', 'collecting', 'moderating', 'scheduled', 'revealed', 'cancelled'];
	const decided = everyState.map((state) => reviewAuthority([pending], 'a', state).decide);
	assert.deepEqual(decided, everyState.map(() => true));
});

/* ------------------------------------------------------------------------ */
/* 2. The route, at the source level                                         */
/*                                                                           */
/* The remaining two thirds of the bug were a missing argument and a prop —   */
/* neither reachable from a unit test, both one edit away from returning.     */
/* These read the files. Same instrument as `lib/server/bindings.test.mts`.   */
/* ------------------------------------------------------------------------ */

test('the loader asks for bodies whatever state the collection is in', () => {
	const source = readFileSync(serverPath, 'utf8');
	/*
	 * The bug stopped requesting bodies once the collection read `revealed`, so
	 * the organizer could no longer READ what they could no longer approve. The
	 * third argument here is a literal `true` and must stay one: anything
	 * conditional is the bug.
	 */
	assert.match(
		source,
		/messages:\s*await\s+listMessages\(\s*context,\s*event\.params\.collectionId,\s*true\s*\)/,
		'the review loader must call listMessages(context, collectionId, true) — an unconditional ' +
			'literal. A conditional third argument is how the organizer lost the ability to read ' +
			'what was still theirs to approve.'
	);
	for (const call of source.matchAll(/listMessages\(([^)]*)\)/g)) {
		const withBodies = call[1]!.split(',')[2]?.trim();
		assert.ok(
			withBodies === 'true' || withBodies === 'false',
			`listMessages(${call[1]}) passes a computed withBodies. It must be a literal: ` +
				'whether a screen holds a stranger’s message is about the screen, never about the day.'
		);
	}
});

test('the moderate action decides through reviewAuthority and never reads the collection state', () => {
	const source = readFileSync(serverPath, 'utf8');
	const start = source.indexOf('moderate: async');
	const end = source.indexOf('\n\t/**', start);
	assert.ok(start >= 0 && end > start, 'could not locate the moderate action — this guard is blind');
	const body = source.slice(start, end);

	assert.ok(
		body.includes('reviewAuthority('),
		'the moderate action must go through reviewAuthority(), which is where the rule is asserted'
	);
	/*
	 * `collection` is still fetched in this action — a 404 for a collection that
	 * is not the caller's comes before anything else. What must never come back
	 * is a BRANCH on its state: that branch is what returned 409 for every
	 * pending message after 09:00.
	 */
	const reads = [...body.matchAll(/collection\??\.state/g)].length;
	assert.equal(
		reads,
		1,
		`the moderate action reads the collection state ${reads} times. It may read it exactly ` +
			'once, to hand it to reviewAuthority for the WORDING of a refusal. Authority ends at ' +
			'the ITEM’s reveal (0008 §3); a second read is a branch, and that branch is the bug ' +
			'that destroyed every unread message at 09:00.'
	);
	assert.match(
		body,
		/reviewAuthority\(\s*ours,\s*itemId,\s*collection\.state\s*\)/,
		'the collection state must reach reviewAuthority and nothing else'
	);
	assert.doesNotMatch(
		body,
		/fail\(\s*409/,
		'the 409 must come from reviewAuthority’s verdict, not from a condition written here'
	);
});

test('a card is read-only only when its own message has revealed', () => {
	const page = readFileSync(pagePath, 'utf8');
	const bindings = [...page.matchAll(/decidable=\{([^}]*)\}/g)].map((m) => m[1]!.trim());
	assert.ok(bindings.length > 0, 'no decidable binding found on the review page — this guard is blind');
	for (const expression of bindings) {
		assert.equal(
			expression,
			'!message.revealed',
			'every message card must take decidable={!message.revealed}. Deriving it from the ' +
				'collection (dayHasCome, collection.state) is what greyed out every message the ' +
				'organizer had not yet read.'
		);
	}
});
