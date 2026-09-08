import adapter from '@sveltejs/adapter-cloudflare';
import { vitePreprocess } from '@sveltejs/vite-plugin-svelte';

/** @type {import('@sveltejs/kit').Config} */
const config = {
	preprocess: vitePreprocess(),
	kit: {
		// TECH.md §5 — SvelteKit SSR at the edge.
		adapter: adapter(),
		alias: {
			$paraglide: './src/lib/paraglide'
		}
		// TECH.md §6 — contributor links carry an opaque secret. Origin checking on
		// form POSTs is on by default; the no-store / no-referrer / noindex headers
		// for /c and /v are set in src/hooks.server.ts.
	}
};

export default config;
