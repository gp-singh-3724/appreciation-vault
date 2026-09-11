import { sequence } from '@sveltejs/kit/hooks';
import { redirect } from '@sveltejs/kit';
import type { Handle } from '@sveltejs/kit';
import { paraglideMiddleware } from '$lib/paraglide/server';
import { cookieMaxAge, cookieName, isLocale } from '$lib/paraglide/runtime';
import { localeChoice } from '$lib/components/contribute/localeChoice';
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

/**
 * The contributor's one tap on the language switch — `?locale=hi` → a cookie.
 *
 * WHAT THIS FIXES. `hi.json` is a complete catalogue: every anchor, every hint,
 * the reveal copy with its worked-through gender agreement. Nothing in `web/src`
 * ever wrote the locale cookie, so the only way to reach any of it was an
 * Accept-Language header — and the one visitor this product is built around, a
 * relative opening a WhatsApp link for the first time, has no cookie by
 * definition and may be holding a phone whose system language is not hers. The
 * switch is the explicit statement; Accept-Language is left where it belongs,
 * one step down the chain as an opening guess (see `project.inlang/paraglide.config.js`).
 *
 * Four properties, all of them load-bearing:
 *
 *   · GET ONLY. A POST carrying the parameter is passed straight through — a 303
 *     here would discard a contributor's message body, which is the one thing in
 *     this product that must never be dropped (`IDEA.md` §6).
 *   · THE PARAMETER IS CONSUMED. The answer is a redirect to the same path with
 *     `locale` removed and every other parameter kept, so nothing durable in the
 *     address bar says anything but the link secret.
 *   · NOT HttpOnly, on purpose. Paraglide's client runtime reads this cookie to
 *     resolve the locale after hydration; making it HttpOnly would give the
 *     server and the browser two different answers on the same page.
 *   · `Secure` only over https, so the switch still works on `localhost` in dev.
 *
 * It runs inside `handleSecrecy`, so the redirect carries the same no-store,
 * no-referrer, noindex headers as the page it came from.
 *
 * ── WHY THERE ARE TWO ANSWERS BELOW ──────────────────────────────────────────
 *
 * A hook may answer a request in two ways, and only one of them can carry a
 * header this hook writes by hand.
 *
 *   · A DOCUMENT REQUEST — the contributor tapping the link with JavaScript off,
 *     or with `data-sveltekit-reload` on the link, which is how `LocaleSwitch`
 *     always sends it. A `Response` returned from here is the response, headers
 *     and all, and it is still inside `handleSecrecy`. This is the road the
 *     switch is designed for.
 *
 *   · A DATA REQUEST (`/c/TOKEN/__data.json?locale=hi`) — Kit refuses to pass a
 *     hook-returned 30x through untouched; it rebuilds it as
 *     `{"type":"redirect"}` JSON (`respond.js` → `data/index.js`) and that
 *     rebuild copies NO headers, so a `set-cookie` written here is dropped on
 *     the floor and the switch silently does nothing. Cookies written through
 *     `event.cookies` survive, because Kit adds them itself on the thrown-
 *     redirect path (`respond.js:421`) — so that is the form used here.
 *     `redirect()` throws, which means this answer escapes `handleSecrecy`; it
 *     is a fetch response that never reaches a cache or a crawler, and Kit
 *     already stamps it `cache-control: private, no-store`.
 *
 * The cookie's attributes are declared once, in `localeChoice`, and rendered
 * into both shapes from there — two spellings of the same cookie is how the
 * server and the client runtime start disagreeing about what language a person
 * chose.
 *
 * Exported, with `handleSecrecy`, only so `locale-choice.test.mts` can drive a
 * real request through them: `sequence()` reads Kit's internal per-request store
 * and cannot be invoked outside a live request, so the test composes these two
 * in the same order the sequence below does.
 */
export const handleLocaleChoice: Handle = ({ event, resolve }) => {
	const choice = localeChoice({
		method: event.request.method,
		url: event.url,
		isLocale,
		cookieName,
		cookieMaxAge
	});
	if (!choice) return resolve(event);
	if (event.isDataRequest) {
		event.cookies.set(choice.cookie.name, choice.cookie.value, choice.cookie.options);
		redirect(303, choice.location);
	}
	return new Response(null, {
		status: 303,
		headers: { location: choice.location, 'set-cookie': choice.setCookie }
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
export const handleSecrecy: Handle = async ({ event, resolve }) => {
	const response = await resolve(event);
	const path = event.url.pathname;
	if (path.startsWith('/c/') || path.startsWith('/r/') || path.startsWith('/v/')) {
		response.headers.set('cache-control', 'no-store, private');
		response.headers.set('referrer-policy', 'no-referrer');
		response.headers.set('x-robots-tag', 'noindex, nofollow, noarchive');
	}
	return response;
};

export const handle = sequence(handleSecrecy, handleLocaleChoice, handleTheme, handleParaglide);
