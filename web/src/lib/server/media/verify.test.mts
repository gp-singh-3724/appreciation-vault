/**
 * Run:  make web-test
 *
 * The hash that gets committed is computed from the bytes actually read back,
 * and a body of the wrong length is refused rather than hashed.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { sha256Hex, VerifyError, verifyObject } from './verify.ts';

const ABC_SHA256 = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';

function fetchReturning(status: number, body: Uint8Array | null, contentLength?: number): typeof fetch {
	return (async () => {
		const headers = new Headers();
		if (contentLength !== undefined) headers.set('content-length', String(contentLength));
		const init = { status, headers };
		return body === null
			? new Response(null, init)
			: new Response(new Uint8Array(body).buffer as ArrayBuffer, init);
	}) as unknown as typeof fetch;
}

test('sha256Hex matches the known vector, from a buffer or a view', async () => {
	const bytes = new TextEncoder().encode('abc');
	assert.equal(await sha256Hex(bytes), ABC_SHA256);
	assert.equal(await sha256Hex(bytes.buffer as ArrayBuffer), ABC_SHA256);
	// A view onto a larger buffer hashes only its own bytes.
	const padded = new Uint8Array(8);
	padded.set(bytes, 2);
	assert.equal(await sha256Hex(padded.subarray(2, 5)), ABC_SHA256);
});

test('verifyObject hashes what it reads back and reports the real size', async () => {
	const bytes = new TextEncoder().encode('abc');
	const verified = await verifyObject(fetchReturning(200, bytes, 3), 'https://r2/x', 3);
	assert.deepEqual(verified, { byteSize: 3, contentHashHex: ABC_SHA256 });
});

test('a body whose length differs from HEAD is refused, not hashed', async () => {
	const bytes = new TextEncoder().encode('abcd');
	await assert.rejects(
		verifyObject(fetchReturning(200, bytes, 4), 'https://r2/x', 3),
		(error: unknown) => error instanceof VerifyError && error.reason === 'size_mismatch'
	);
});

test('absent, empty and oversize objects are each refused with their reason', async () => {
	await assert.rejects(
		verifyObject(fetchReturning(404, null), 'https://r2/x', 3),
		(error: unknown) => error instanceof VerifyError && error.reason === 'absent'
	);
	await assert.rejects(
		verifyObject(fetchReturning(200, new Uint8Array(0), 0), 'https://r2/x', 0),
		(error: unknown) => error instanceof VerifyError && error.reason === 'empty'
	);
	await assert.rejects(
		verifyObject(fetchReturning(200, new Uint8Array(16), 16), 'https://r2/x', 16, 8),
		(error: unknown) => error instanceof VerifyError && error.reason === 'oversize'
	);
	// A content-length header over the limit is refused before the body is read.
	await assert.rejects(
		verifyObject(fetchReturning(200, new Uint8Array(4), 99), 'https://r2/x', 4, 8),
		(error: unknown) => error instanceof VerifyError && error.reason === 'oversize'
	);
});
