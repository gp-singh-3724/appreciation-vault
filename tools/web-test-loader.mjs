// Module resolution for `node --test` over web/src.
//
//   node --import ./tools/web-test-loader.mjs --test 'web/src/**/*.test.mts'
//
// web/ has no test runner dependency and adds none (see the header of
// web/src/lib/components/contribute/nudge.test.mts). Node 26 runs `.mts` files
// with type stripping on its own; what it cannot do on its own is resolve the
// two import shapes SvelteKit source is written in:
//
//   1. extensionless relative imports  — `./crypto`, `../env`
//   2. the `$lib/...` alias             — `$lib/log`
//
// Both are what `svelte-check` expects, and `tsconfig.json` (not owned here) does
// not allow the `.ts`-suffixed form Node wants. Rather than keep every testable
// module import-free, this hook rewrites those two shapes to real files and
// nothing else. `$app/*` and `$env/*` are deliberately NOT mapped: a module that
// imports them needs the Kit runtime, and a test that reaches one should fail
// loudly rather than run against a stub.
import { registerHooks } from 'node:module';
import { statSync } from 'node:fs';
import { dirname, resolve as resolvePath } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const webLib = resolvePath(here, '..', 'web', 'src', 'lib');

function isFile(path) {
	try {
		return statSync(path).isFile();
	} catch {
		return false;
	}
}

/** `./crypto` → `./crypto.ts`; `./media` → `./media/index.ts`. Exact files win. */
function withExtension(path) {
	if (isFile(path)) return path;
	for (const ext of ['.ts', '.mts', '.js', '.mjs']) {
		if (isFile(path + ext)) return path + ext;
	}
	for (const index of ['/index.ts', '/index.js']) {
		if (isFile(path + index)) return path + index;
	}
	return null;
}

registerHooks({
	resolve(specifier, context, next) {
		if (specifier.startsWith('$lib/')) {
			const target = withExtension(resolvePath(webLib, specifier.slice('$lib/'.length)));
			if (target) return { url: pathToFileURL(target).href, shortCircuit: true };
		}
		const relative = specifier.startsWith('./') || specifier.startsWith('../');
		if (relative && context.parentURL && context.parentURL.startsWith('file:')) {
			const base = fileURLToPath(new URL(specifier, context.parentURL));
			const target = withExtension(base);
			if (target && target !== base) return { url: pathToFileURL(target).href, shortCircuit: true };
		}
		return next(specifier, context);
	}
});
