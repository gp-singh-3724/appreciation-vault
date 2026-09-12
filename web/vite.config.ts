import { sveltekit } from '@sveltejs/kit/vite';
import { paraglideVitePlugin } from '@inlang/paraglide-js';
import { defineConfig } from 'vite';

export default defineConfig({
	plugins: [
		// Must run before sveltekit() so $lib/paraglide exists when Kit syncs.
		// TECH.md §3.1 — i18n from day one, in both web and app.
		paraglideVitePlugin({
			project: './project.inlang',
			outdir: './src/lib/paraglide',
			// No URL-segment strategy: a contributor link is a bare opaque token
			// (TECH.md §6) and prefixing it with /en or /hi would change every
			// link that has already been pasted into a WhatsApp thread (§7.2).
			strategy: ['cookie', 'preferredLanguage', 'baseLocale'],
			cookieName: 'av_locale'
		}),
		sveltekit()
	],

	server: {
		// Pinned to 127.0.0.1 to match `site_url` in supabase/config.toml, and
		// NOT left at Vite's default.
		//
		// Vite serves `localhost`, which for auth is a different origin from
		// 127.0.0.1: the PKCE verifier cookie is set on whichever origin asked
		// for the link, and GoTrue's allow-list names 127.0.0.1. With the two out
		// of step, GoTrue refuses the app's /o/auth/callback redirect, silently
		// falls back to site_url, and drops the code on a route that does not
		// handle one — so the sign-in mail arrives and clicking it does nothing
		// at all. Making the dev origin the trusted origin is the whole fix.
		host: '127.0.0.1',
		port: 5173,
		strictPort: true
	}
});
