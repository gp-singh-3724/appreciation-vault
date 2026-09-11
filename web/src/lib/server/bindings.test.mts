/**
 * Run:  make web-test
 *
 * `web/wrangler.jsonc` claims that every `platform.env.<NAME>` binding the app
 * reads is declared there. This is the check behind that claim, in both
 * directions: a binding the code reads but the file does not declare would
 * deploy fine and silently degrade to per-isolate behaviour (the payment
 * store's webhook dedupe went out exactly that way once — `AV_PAYMENTS` read
 * in payments/store.ts, absent from the file); a declared binding nothing
 * reads is a resource the owner is told to create for no reason.
 *
 * Secrets are not bindings and are not scanned: they go through
 * `require(platform, name)` / `read(platform, name)` with a variable, which the
 * pattern below deliberately does not match.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import { isKVLike, KvPaymentStore, paymentStoreFor } from './payments/store.ts';

const here = dirname(fileURLToPath(import.meta.url));
const webSrc = resolve(here, '..', '..');
const wranglerPath = resolve(webSrc, '..', 'wrangler.jsonc');

/** Strips `//` and `/* *​/` comments outside string literals; wrangler's JSONC. */
function stripJsonc(text: string): string {
	let out = '';
	let i = 0;
	let inString = false;
	while (i < text.length) {
		const ch = text[i]!;
		const next = text[i + 1];
		if (inString) {
			out += ch;
			if (ch === '\\' && next !== undefined) {
				out += next;
				i += 2;
				continue;
			}
			if (ch === '"') inString = false;
			i += 1;
			continue;
		}
		if (ch === '"') {
			inString = true;
			out += ch;
			i += 1;
			continue;
		}
		if (ch === '/' && next === '/') {
			while (i < text.length && text[i] !== '\n') i += 1;
			continue;
		}
		if (ch === '/' && next === '*') {
			i += 2;
			while (i < text.length && !(text[i] === '*' && text[i + 1] === '/')) i += 1;
			i += 2;
			continue;
		}
		out += ch;
		i += 1;
	}
	return out;
}

function sourceFiles(dir: string, acc: string[] = []): string[] {
	for (const entry of readdirSync(dir)) {
		const path = join(dir, entry);
		if (statSync(path).isDirectory()) {
			sourceFiles(path, acc);
		} else if (/\.(ts|mts|svelte)$/.test(entry) && !/\.test\.mts$/.test(entry)) {
			acc.push(path);
		}
	}
	return acc;
}

/** `platform?.env?.NAME`, `platform.env.NAME`, `platform?.env?.['NAME']`. */
const BINDING_READ = /platform\??\.env\??\.(?:\[\s*['"]([A-Za-z_][A-Za-z0-9_]*)['"]\s*\]|([A-Za-z_][A-Za-z0-9_]*))/g;

function bindingsRead(): Map<string, string[]> {
	const found = new Map<string, string[]>();
	for (const file of sourceFiles(webSrc)) {
		const text = readFileSync(file, 'utf8');
		for (const match of text.matchAll(BINDING_READ)) {
			const name = match[1] ?? match[2]!;
			found.set(name, [...(found.get(name) ?? []), file.slice(webSrc.length + 1)]);
		}
	}
	return found;
}

interface Wrangler {
	kv_namespaces?: { binding: string; id: string }[];
	r2_buckets?: { binding: string; bucket_name: string }[];
}

function declared(): { kv: Set<string>; r2: Set<string> } {
	const config = JSON.parse(stripJsonc(readFileSync(wranglerPath, 'utf8'))) as Wrangler;
	return {
		kv: new Set((config.kv_namespaces ?? []).map((entry) => entry.binding)),
		r2: new Set((config.r2_buckets ?? []).map((entry) => entry.binding))
	};
}

test('every binding the server code reads is declared in wrangler.jsonc', () => {
	const read = bindingsRead();
	const { kv, r2 } = declared();
	assert.ok(read.size >= 4, `expected the known binding reads to be found, saw ${[...read.keys()].join(', ')}`);
	const missing = [...read.entries()].filter(([name]) => !kv.has(name) && !r2.has(name));
	assert.deepEqual(
		missing,
		[],
		`read in code but not declared in wrangler.jsonc: ${missing.map(([n, f]) => `${n} (${f.join(', ')})`).join('; ')}`
	);
});

test('every KV and R2 binding wrangler.jsonc declares is read somewhere', () => {
	const read = bindingsRead();
	const { kv, r2 } = declared();
	const unread = [...kv, ...r2].filter((name) => !read.has(name));
	assert.deepEqual(unread, [], `declared but never read: ${unread.join(', ')}`);
});

test('AV_PAYMENTS is declared, and a bound namespace is what the payment store writes to', async () => {
	const { kv } = declared();
	assert.ok(kv.has('AV_PAYMENTS'));

	const puts: string[] = [];
	const fakeKv = {
		async get() {
			return null;
		},
		async put(key: string) {
			puts.push(key);
		}
	};
	assert.ok(isKVLike(fakeKv));
	const store = paymentStoreFor({ env: { AV_PAYMENTS: fakeKv } });
	assert.ok(store instanceof KvPaymentStore, 'a bound AV_PAYMENTS must be used, not the isolate map');
	await store.recordEvent('razorpay', 'evt_1');
	assert.equal(puts.length, 1, 'the event record must reach the namespace, not the isolate map');
	assert.ok(!(paymentStoreFor({ env: {} }) instanceof KvPaymentStore));
});
