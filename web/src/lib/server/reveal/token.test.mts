/**
 * Run:  make web-test   (node --import ./tools/web-test-loader.mjs --test 'web/src/**\/*.test.mts')
 *
 * The recipient capability. What matters: a token opens only for the kind it
 * was minted as, only under the key it was signed with, and never after a
 * single byte has changed. Everything else in the reveal assumes those three.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { isWellFormedToken, mintRecipientToken, openRecipientToken } from './token.ts';

const KEY = crypto.getRandomValues(new Uint8Array(32));
const OTHER_KEY = crypto.getRandomValues(new Uint8Array(32));
const VAULT = '11111111-1111-4111-8111-111111111111';
const PERSON = '22222222-2222-4222-8222-222222222222';
const COLLECTION = '33333333-3333-4333-8333-333333333333';

test('a reveal token round-trips its three ids and nothing else', async () => {
	const token = await mintRecipientToken(KEY, {
		kind: 'reveal',
		collectionId: COLLECTION,
		vaultId: VAULT,
		personId: PERSON
	});
	assert.ok(isWellFormedToken(token));
	const claims = await openRecipientToken(KEY, token, 'reveal');
	assert.deepEqual(
		claims && { ...claims, issuedAt: 0 },
		{ kind: 'reveal', collectionId: COLLECTION, vaultId: VAULT, personId: PERSON, issuedAt: 0 }
	);
	// No name, no message, no secret inside: the body is inspectable and must
	// carry ids only.
	const body = JSON.parse(Buffer.from(token.split('.')[0]!, 'base64url').toString('utf8'));
	assert.deepEqual(Object.keys(body).sort(), ['cid', 'iat', 'kind', 'pid', 'v', 'vid']);
});

test('a vault token has no collection and opens only as a vault token', async () => {
	const token = await mintRecipientToken(KEY, {
		kind: 'vault',
		collectionId: null,
		vaultId: VAULT,
		personId: PERSON
	});
	const claims = await openRecipientToken(KEY, token, 'vault');
	assert.equal(claims?.collectionId, null);
	// Presenting a vault token where a reveal is expected resolves to nothing.
	assert.equal(await openRecipientToken(KEY, token, 'reveal'), null);
});

test('a reveal token cannot be presented as a vault token', async () => {
	const token = await mintRecipientToken(KEY, {
		kind: 'reveal',
		collectionId: COLLECTION,
		vaultId: VAULT,
		personId: PERSON
	});
	assert.equal(await openRecipientToken(KEY, token, 'vault'), null);
});

test('a token signed under another key, or altered by one character, is nothing', async () => {
	const token = await mintRecipientToken(KEY, {
		kind: 'reveal',
		collectionId: COLLECTION,
		vaultId: VAULT,
		personId: PERSON
	});
	assert.equal(await openRecipientToken(OTHER_KEY, token, 'reveal'), null);

	const [body, mac] = token.split('.') as [string, string];
	const flipped = (body[0] === 'A' ? 'B' : 'A') + body.slice(1);
	assert.equal(await openRecipientToken(KEY, `${flipped}.${mac}`, 'reveal'), null);
	assert.equal(await openRecipientToken(KEY, `${body}.${mac.slice(0, -1)}x`, 'reveal'), null);
});

test('malformed path segments never reach the HMAC', async () => {
	for (const bad of ['', 'dev-preview-birthday', 'abc', 'a.b', 'no-dot-at-all-'.repeat(4), '..']) {
		assert.equal(isWellFormedToken(bad), false, bad);
		assert.equal(await openRecipientToken(KEY, bad, 'reveal'), null, bad);
	}
});

test('minting refuses ids that are not uuids, and a reveal without a collection', async () => {
	await assert.rejects(
		mintRecipientToken(KEY, { kind: 'reveal', collectionId: null, vaultId: VAULT, personId: PERSON })
	);
	await assert.rejects(
		mintRecipientToken(KEY, { kind: 'vault', collectionId: null, vaultId: 'vault-1', personId: PERSON })
	);
});
