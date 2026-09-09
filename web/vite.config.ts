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
	]
});
