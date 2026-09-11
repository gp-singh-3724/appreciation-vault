/**
 * Run:  cd web && node --test 'src/lib/recipient.test.mts'
 *       or:  make web-test
 *
 * The two rules in `recipient.ts`, where the cost of getting them wrong is a
 * person losing a dead relative's words. `.mts` for the reason given at length
 * in `components/contribute/nudge.test.mts`.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { decideRevoke, isClaimReturnTo } from './recipient.ts';

/* ── Stopping a reveal link ─────────────────────────────────────────────── */

test('before any claim, stopping a live link is the organizer call it always was', () => {
	assert.equal(decideRevoke({ liveCount: 1, claimed: false, confirmed: false }), 'revoke');
	assert.equal(decideRevoke({ liveCount: 3, claimed: false, confirmed: false }), 'revoke');
});

test('nothing live is nothing to stop, claimed or not', () => {
	assert.equal(decideRevoke({ liveCount: 0, claimed: false, confirmed: false }), 'nothing_live');
	assert.equal(decideRevoke({ liveCount: 0, claimed: true, confirmed: true }), 'nothing_live');
});

/*
 * THE TEST THAT MATTERS. The recipient's /v vault token is minted from the /r
 * resolution, so an unconfirmed POST here would take an iPhone recipient's only
 * reader away from her — and the POST is reachable whether or not the page drew
 * a button for it.
 */
test('a claimed vault refuses an unconfirmed revoke, however the POST arrived', () => {
	assert.equal(decideRevoke({ liveCount: 1, claimed: true, confirmed: false }), 'confirm_claimed');
	assert.equal(decideRevoke({ liveCount: 2, claimed: true, confirmed: false }), 'confirm_claimed');
});

test('"could not tell" counts as claimed', () => {
	assert.equal(decideRevoke({ liveCount: 1, claimed: null, confirmed: false }), 'confirm_claimed');
});

/*
 * The inverse bug: once anybody claimed, the old UI hid the control entirely, so
 * the wrong-claim case — the only case the copy is written for — had no way out.
 */
test('a confirmed revoke goes through after a claim, including when the claim could not be read', () => {
	assert.equal(decideRevoke({ liveCount: 1, claimed: true, confirmed: true }), 'revoke');
	assert.equal(decideRevoke({ liveCount: 1, claimed: null, confirmed: true }), 'revoke');
});

/* ── Who is signing in ──────────────────────────────────────────────────── */

test('the claim page, with or without a secret in the query, is a recipient', () => {
	assert.equal(isClaimReturnTo('/o/account/claim'), true);
	assert.equal(isClaimReturnTo('/o/account/claim?token=abc'), true);
	assert.equal(isClaimReturnTo('/o/account/claim/vault'), true);
});

test('every other place under /o is the organizer', () => {
	assert.equal(isClaimReturnTo(null), false);
	assert.equal(isClaimReturnTo('/o'), false);
	assert.equal(isClaimReturnTo('/o/account'), false);
	assert.equal(isClaimReturnTo('/o/account/recover'), false);
	// Not a prefix match on the bare string: this is a different route.
	assert.equal(isClaimReturnTo('/o/account/claimed-by-someone'), false);
});
