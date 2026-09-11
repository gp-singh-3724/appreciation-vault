/**
 * Run:  make web-test
 *
 * The commit after the write: the hash the SERVER computed reaches
 * `media_commit`, the row is found by its key, and nothing here can un-succeed
 * a submission that has already happened.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { ServiceRoleError } from '../service_role.ts';
import {
	commitAfterSubmit,
	mediaCommitter,
	serviceRolePort,
	type MediaCommitPort
} from './commit.ts';

const SHA = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';

function port(over: Partial<MediaCommitPort> = {}) {
	const commits: { mediaId: string; hash: string; size: number }[] = [];
	const p: MediaCommitPort = {
		async mediaIdForKey(key) {
			return key === 'collections/c/known.webp' ? 'media-1' : null;
		},
		async commit(mediaId, hash, size) {
			commits.push({ mediaId, hash, size });
		},
		...over
	};
	return { port: p, commits };
}

test('a known key is committed with the server-computed hash and size', async () => {
	const { port: p, commits } = port();
	const outcome = await mediaCommitter(p)({
		r2Key: 'collections/c/known.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.deepEqual(outcome, { status: 'committed', mediaId: 'media-1' });
	assert.deepEqual(commits, [{ mediaId: 'media-1', hash: SHA, size: 3 }]);
});

test('a key submit_contribution never inserted is reported, not invented', async () => {
	const { port: p, commits } = port();
	const outcome = await mediaCommitter(p)({
		r2Key: 'collections/c/unknown.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.deepEqual(outcome, { status: 'not_found' });
	assert.equal(commits.length, 0);
});

test('PGRST202 — the function is not on this deployment — is named as such', async () => {
	const { port: p } = port({
		async commit() {
			throw new ServiceRoleError('rpc.media_commit', 404, 'PGRST202');
		}
	});
	const outcome = await mediaCommitter(p)({
		r2Key: 'collections/c/known.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.deepEqual(outcome, { status: 'function_missing' });
});

test('a hash that is not a sha256, or a size that is not positive, never reaches the database', async () => {
	const { port: p, commits } = port();
	await assert.rejects(
		mediaCommitter(p)({ r2Key: 'collections/c/known.webp', contentHashHex: 'abc', byteSize: 3 })
	);
	await assert.rejects(
		mediaCommitter(p)({ r2Key: 'collections/c/known.webp', contentHashHex: SHA, byteSize: 0 })
	);
	assert.equal(commits.length, 0);
});

test('commitAfterSubmit never throws — the words are already written', async () => {
	const boom = async () => {
		throw new Error('database on fire');
	};
	const outcome = await commitAfterSubmit(boom, {
		r2Key: 'collections/c/known.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.equal(outcome.status, 'failed');
	const unconfigured = await commitAfterSubmit(null, {
		r2Key: 'collections/c/known.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.deepEqual(unconfigured, { status: 'failed', code: 'unconfigured' });
});

/**
 * The wire shape, pinned. 0008 §6 defines ONE `public.media_commit(p_media_id,
 * p_content_hash, p_byte_size)`, EXECUTE granted to service_role alone, and
 * supabase/tests/04 TEST 15a asserts no receipt-bearing overload exists.
 * PostgREST resolves a function by its parameter NAMES, so a body with a
 * fourth key — a receipt secret, say — would be PGRST202 on every commit and
 * every contributor photo would stay `pending` with a log line as the only
 * trace. This test is what fails if either side drifts.
 */
test('the production port sends exactly the 0008 contract, as service_role, and nothing else', async () => {
	const calls: { url: string; init: RequestInit }[] = [];
	const fakeFetch: typeof fetch = async (input, init) => {
		const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
		calls.push({ url, init: init ?? {} });
		if (url.includes('/rest/v1/media_object?')) {
			return new Response(JSON.stringify([{ id: 'media-1' }]), { status: 200 });
		}
		return new Response(JSON.stringify({ media_id: 'media-1', state: 'uploaded' }), {
			status: 200
		});
	};
	const config = { supabaseUrl: 'https://db.example', serviceRoleKey: 'service-key' };
	const outcome = await mediaCommitter(serviceRolePort(config, fakeFetch))({
		r2Key: 'collections/c/known.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.deepEqual(outcome, { status: 'committed', mediaId: 'media-1' });
	assert.equal(calls.length, 2);

	// 1. the row is found by its key, as a projection that names only `id`.
	const lookup = new URL(calls[0]!.url);
	assert.equal(lookup.pathname, '/rest/v1/media_object');
	assert.equal(lookup.searchParams.get('select'), 'id');
	assert.equal(lookup.searchParams.get('r2_key'), 'eq.collections/c/known.webp');
	assert.equal(calls[0]!.init.method, 'GET');

	// 2. the RPC: service_role bearer, the three named parameters, the hash in
	//    Postgres' own hex form — and NO other key.
	const rpc = calls[1]!;
	assert.equal(rpc.url, 'https://db.example/rest/v1/rpc/media_commit');
	assert.equal(rpc.init.method, 'POST');
	const headers = rpc.init.headers as Record<string, string>;
	assert.equal(headers.authorization, 'Bearer service-key');
	assert.equal(headers.apikey, 'service-key');
	const body = JSON.parse(String(rpc.init.body)) as Record<string, unknown>;
	assert.deepEqual(Object.keys(body).sort(), ['p_byte_size', 'p_content_hash', 'p_media_id']);
	assert.deepEqual(body, { p_media_id: 'media-1', p_content_hash: `\\x${SHA}`, p_byte_size: 3 });
	assert.ok(!('p_receipt_secret' in body), 'a receipt on the commit would be PGRST202 against 0008');
});

test('42501 from the function — the wrong caller — is reported as failed with its SQLSTATE, not thrown', async () => {
	const fakeFetch: typeof fetch = async (input) => {
		const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
		if (url.includes('/rest/v1/media_object?')) {
			return new Response(JSON.stringify([{ id: 'media-1' }]), { status: 200 });
		}
		return new Response(JSON.stringify({ code: '42501', message: 'refused' }), { status: 403 });
	};
	const config = { supabaseUrl: 'https://db.example', serviceRoleKey: 'service-key' };
	const outcome = await commitAfterSubmit(mediaCommitter(serviceRolePort(config, fakeFetch)), {
		r2Key: 'collections/c/known.webp',
		contentHashHex: SHA,
		byteSize: 3
	});
	assert.deepEqual(outcome, { status: 'failed', code: '42501' });
});
