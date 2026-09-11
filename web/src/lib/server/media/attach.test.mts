/**
 * Run:  make web-test
 *
 * The form path's `media` field. The regression this guards: before, a
 * client-written `{ r2_key, mime, byte_size }` went straight into `p_media`.
 * Now nothing but a descriptor this server signed for THIS collection does,
 * and a descriptor without a content hash is not a descriptor.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { signTicket } from '../crypto.ts';
import type { ServerConfig } from '../env.ts';
import { attachmentFromForm } from './attach.ts';
import { mintDescriptor, openDescriptor } from './tickets.ts';

const config: ServerConfig = {
	supabaseUrl: 'http://localhost',
	supabaseAnonKey: 'anon',
	sessionKey: crypto.getRandomValues(new Uint8Array(32)),
	r2: null
};
const COLLECTION = '33333333-3333-4333-8333-333333333333';
const OTHER = '44444444-4444-4444-8444-444444444444';
const SHA = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';

test('the old client-written JSON shape is refused and the words go through without a photo', async () => {
	const raw = JSON.stringify({ r2_key: 'collections/other/steal.webp', mime: 'image/webp', byte_size: 10 });
	const result = await attachmentFromForm(config, raw, COLLECTION);
	assert.deepEqual(result, { attachment: null, dropped: 'invalid' });
});

test('an absent field is simply no photo', async () => {
	assert.deepEqual(await attachmentFromForm(config, null, COLLECTION), {
		attachment: null,
		dropped: 'absent'
	});
	assert.deepEqual(await attachmentFromForm(config, '', COLLECTION), {
		attachment: null,
		dropped: 'absent'
	});
});

test('a descriptor this server minted yields exactly the three p_media fields plus the hash', async () => {
	const token = await mintDescriptor(config, {
		collectionId: COLLECTION,
		key: 'contrib/abc.webp',
		mime: 'image/webp',
		size: 3,
		contentHashHex: SHA
	});
	const result = await attachmentFromForm(config, token, COLLECTION);
	assert.deepEqual(result, {
		attachment: {
			args: { r2_key: 'contrib/abc.webp', mime: 'image/webp', byte_size: 3 },
			contentHashHex: SHA
		},
		dropped: null
	});
});

test('a descriptor minted for another collection is refused', async () => {
	const token = await mintDescriptor(config, {
		collectionId: OTHER,
		key: 'contrib/abc.webp',
		mime: 'image/webp',
		size: 3,
		contentHashHex: SHA
	});
	assert.deepEqual(await attachmentFromForm(config, token, COLLECTION), {
		attachment: null,
		dropped: 'invalid'
	});
});

test('a descriptor without a content hash is not a descriptor', async () => {
	// Signed under the right key with the right purpose, but minted by a path
	// that verified nothing.
	const forged = await signTicket(config.sessionKey, 'media.sign.v1', {
		v: 1,
		kind: 'media',
		cid: COLLECTION,
		key: 'contrib/abc.webp',
		mime: 'image/webp',
		size: 3,
		exp: Math.floor(Date.now() / 1000) + 600
	});
	assert.deepEqual(await attachmentFromForm(config, forged, COLLECTION), {
		attachment: null,
		dropped: 'invalid'
	});
	await assert.rejects(openDescriptor(config, forged, COLLECTION));
});

test('minting refuses a hash that is not a sha256', async () => {
	await assert.rejects(
		mintDescriptor(config, {
			collectionId: COLLECTION,
			key: 'contrib/abc.webp',
			mime: 'image/webp',
			size: 3,
			contentHashHex: 'nope'
		})
	);
});
