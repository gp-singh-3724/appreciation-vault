import { sequence } from '@sveltejs/kit/hooks';
import type { Handle } from '@sveltejs/kit';
import { paraglideMiddleware } from '$lib/paraglide/server';
import { THEME_COOKIE, themeFromCookie } from '$lib/theme';

/**
 * Stamps `<html data-theme>` before the response leaves the edge.
 *
 * `+layout.server.ts` resolves the same cookie through the same helper and hands
 * the value to the client for the toggle; this hook exists because a layout load
 * cannot write an attribute on `<html>`, and DESIGN.md §5.1 will not tolerate a
 * light flash on the way to dark.
 */
const handleTheme: Handle = ({ event, resolve }) => {
	const theme = themeFromCookie(event.cookies.get(THEME_COOKIE));
	event.locals.theme = theme;
	return resolve(event, {
		transformPageChunk: ({ html }) => html.replace('%av.theme%', theme)
	});
};

/** TECH.md §3.1 — i18n from day one. Resolves the locale and fills `<html lang>`. */
const handleParaglide: Handle = ({ event, resolve }) =>
	paraglideMiddleware(event.request, ({ request, locale }) => {
		event.request = request;
		return resolve(event, {
			transformPageChunk: ({ html }) => html.replace('%paraglide.lang%', locale)
		});
	});

/**
 * TECH.md §6 — the contributor link is an opaque secret in the URL path, and so
 * are the recipient's reveal and vault links. Nothing under /c, /r or /v may be
 * stored by a shared cache or handed to a search engine, and the token must not
 * leak sideways through a referrer.
 */
const handleSecrecy: Handle = async ({ event, resolve }) => {
	const response = await resolve(event);
	const path = event.url.pathname;
	if (path.startsWith('/c/') || path.startsWith('/r/') || path.startsWith('/v/')) {
		response.headers.set('cache-control', 'no-store, private');
		response.headers.set('referrer-policy', 'no-referrer');
		response.headers.set('x-robots-tag', 'noindex, nofollow, noarchive');
	}
	return response;
};

export const handle = sequence(handleSecrecy, handleTheme, handleParaglide);
