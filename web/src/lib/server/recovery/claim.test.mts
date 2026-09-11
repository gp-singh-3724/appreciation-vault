/**
 * Run:  make web-test
 *
 * What a claimant presents, classified. The one thing this pins is the
 * ORDER: a handover code with its dashes is also a well-shaped reveal secret,
 * and the first version of the claim route classified it as one — it went
 * across raw, hashed to nothing, and a recipient holding a perfectly good
 * code was told it did not work. Found against the live stack; kept here so
 * it stays found.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { mintCode, normaliseCode } from './code.ts';
import { parsePresented } from './store.ts';
import { revealSecretFrom } from '../reveal/secret.ts';

/** What app.mint_secret() produces: two uuids without dashes. */
const SECRET = '0123456789abcdef'.repeat(4);

test('a handover code, as minted or as a person types it, is a handover code', () => {
	const code = mintCode('handover');
	for (const typed of [code, code.toLowerCase(), ` ${code} `, code.replace(/-/g, ' '), code.replace(/-/g, '')]) {
		const presented = parsePresented(typed);
		assert.equal(presented?.kind, 'handover', typed);
		// And it normalises to the same 24 characters the organizer's hash was made from.
		assert.equal(normaliseCode((presented as { code: string }).code), normaliseCode(code));
	}
});

test('a reveal secret — bare, as a path, or as the whole link — is a reveal secret', () => {
	for (const typed of [
		SECRET,
		`/r/${SECRET}`,
		`https://example.test/r/${SECRET}`,
		`https://example.test/r/${SECRET}?utm=x`,
		`  https://example.test/r/${SECRET}\n`
	]) {
		assert.deepEqual(parsePresented(typed), { kind: 'reveal', secret: SECRET }, typed);
	}
});

test('a secret never passes as a handover code, and a code never passes as a secret', () => {
	// 64 hex characters are all in the Crockford alphabet, so normalisation
	// keeps every one of them — 64 is not 24, so it is not a code.
	assert.equal(parsePresented(SECRET)?.kind, 'reveal');
	// A 33-character dashed code satisfies the secret SHAPE; the order of the
	// checks is what keeps it a code.
	const code = mintCode('handover');
	assert.notEqual(revealSecretFrom(code), null, 'the shape overlap this test exists for');
	assert.equal(parsePresented(code)?.kind, 'handover');
});

test('nothing that is neither is anything', () => {
	for (const typed of ['', '   ', 'hello', 'AVH-1234', '/r/short', 'https://example.test/c/' + SECRET]) {
		assert.equal(parsePresented(typed), null, JSON.stringify(typed));
	}
});
