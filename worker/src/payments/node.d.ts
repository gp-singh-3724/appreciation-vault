/**
 * Minimal ambient declarations for the Node builtins the tests in this
 * directory use.
 *
 * The worker's `tsconfig.json` sets `"types": ["@cloudflare/workers-types"]` and
 * `"lib": ["es2022"]` — correctly, because that is the runtime the worker
 * deploys to, and letting Node globals type-check inside worker source would
 * hide a real deployment failure.
 *
 * The vitest suite runs on Node, though, and two of its tests genuinely need
 * Node:
 *
 *   `node:crypto`  — an implementation of HMAC-SHA256 that is NOT the one under
 *                    test. Verifying WebCrypto against WebCrypto proves nothing;
 *                    verifying it against OpenSSL is a real cross-check.
 *   `node:fs`      — `payment_gate.test.ts` reads the migrations and the reveal
 *                    job to assert that the reveal path never consults payment
 *                    state.
 *
 * The proper fix is `@types/node` in `worker/package.json`, which is outside
 * this area to edit. These declarations cover exactly the members used, so
 * nothing else in the worker becomes accidentally Node-shaped.
 */

declare module 'node:crypto' {
	interface Hmac {
		update(data: string): Hmac;
		digest(encoding: 'hex' | 'base64'): string;
	}
	export function createHmac(algorithm: string, key: string): Hmac;
	export function randomBytes(size: number): { toString(encoding: 'hex' | 'base64'): string };
}

declare module 'node:fs' {
	export function readFileSync(path: string, encoding: 'utf8'): string;
}

declare module 'node:path' {
	export function resolve(...segments: string[]): string;
	export function dirname(path: string): string;
}

declare module 'node:url' {
	export function fileURLToPath(url: string): string;
}

/**
 * `import.meta.url` is available in every ESM runtime this repo uses; the
 * `es2022` lib simply does not declare it without `@types/node` or the DOM lib.
 */
interface ImportMeta {
	readonly url: string;
}
