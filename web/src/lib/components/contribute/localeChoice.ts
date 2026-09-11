/**
 * The contributor's own language choice, as a link.
 *
 * ── Why a link and a query parameter, and not a `<select>` with an onchange ──
 *
 * A contributor arrives from WhatsApp, on a phone that is not hers in a third of
 * the families this product is for, and she may have JavaScript off, a webview
 * with a stale runtime, or a connection that died mid-hydration. The language
 * switch is the one control on the page that has to work before anything else
 * does — if it needs JS, the person who most needs Hindi is the least likely to
 * get it. So it is an ordinary `<a href>` that the server turns into a cookie
 * and a redirect (`hooks.server.ts`), which is the only mechanism on the page
 * that works with nothing running in the browser at all.
 *
 * Paraglide's own `setLocale()` is deliberately NOT used: it writes the cookie
 * from client JS and reloads, which is the same outcome on a good phone and no
 * outcome at all on a bad one.
 *
 * THE PARAMETER NEVER STAYS IN THE URL. The hook answers with a redirect to the
 * same path without it, so the contributor's address bar keeps carrying exactly
 * one thing — the link secret (`TECH.md` §6) — and a pasted or re-shared URL
 * cannot pin a stranger to someone else's language.
 *
 * No imports, so `node --test` can load it directly.
 */

/** The query parameter the switch sets, and the only one the hook acts on. */
export const LOCALE_PARAM = 'locale';

/**
 * The href for choosing `locale` from the page currently at `url`.
 *
 * Relative on purpose (path + query, never an origin): the token is in the path,
 * and a switch that rebuilt an absolute URL would be one proxy misconfiguration
 * away from sending it somewhere else. Every other query parameter is preserved,
 * because `?prompt_id=` is how the no-JS anchor picker carries the contributor's
 * choice and switching language must not discard it.
 */
export function localeHref(url: { pathname: string; search: string }, locale: string): string {
	const params = new URLSearchParams(url.search);
	params.set(LOCALE_PARAM, locale);
	return `${url.pathname}?${params.toString()}`;
}

/**
 * The cookie the switch writes, declared ONCE and rendered two ways.
 *
 * The hook needs both shapes and they must not be allowed to disagree: a
 * hand-built `set-cookie` header for the ordinary document redirect (which is
 * what keeps the switch working with no JavaScript at all), and the structured
 * form `event.cookies.set()` takes for the request shapes where Kit rebuilds
 * the response and a header written by hand would be silently discarded. Two
 * literal spellings of "SameSite=Lax, not HttpOnly, Path=/" is exactly how a
 * locale bug becomes invisible, so `setCookie` below is serialised from these
 * options rather than written out beside them.
 */
export interface LocaleCookie {
	readonly name: string;
	readonly value: string;
	/** Exactly the option bag `event.cookies.set()` expects. */
	readonly options: {
		readonly path: '/';
		readonly maxAge: number;
		/**
		 * Lax, not Strict: the contributor arrives by a cross-site navigation from
		 * WhatsApp, and a Strict cookie is not sent on the one hop that matters.
		 */
		readonly sameSite: 'lax';
		/**
		 * Not HttpOnly — Paraglide's client runtime reads this cookie to resolve
		 * the locale after hydration, and a cookie the browser cannot see would
		 * give the server and the page two different answers on one screen.
		 * `event.cookies.set()` defaults this to true, so it is stated.
		 */
		readonly httpOnly: false;
		/** Only over https, so the switch still works on localhost in dev. */
		readonly secure: boolean;
	};
}

/** What the server should answer with, or null to let the request through. */
export interface LocaleChoice {
	/** Relative: path plus the remaining query, with `locale` consumed. */
	readonly location: string;
	/** The chosen locale, already validated by `isLocale`. */
	readonly locale: string;
	/** For `event.cookies.set()`. */
	readonly cookie: LocaleCookie;
	/** The same cookie, as a complete `set-cookie` header value. */
	readonly setCookie: string;
}

/** One cookie, one set of attributes, rendered as a header. */
function serialiseCookie(cookie: LocaleCookie): string {
	const { options } = cookie;
	return [
		`${cookie.name}=${cookie.value}`,
		`Path=${options.path}`,
		`Max-Age=${options.maxAge}`,
		`SameSite=${options.sameSite === 'lax' ? 'Lax' : options.sameSite}`,
		...(options.httpOnly ? ['HttpOnly'] : []),
		...(options.secure ? ['Secure'] : [])
	].join('; ');
}

/**
 * The server half of the switch, as a pure function so the rules below are
 * testable without a request store or a running Kit.
 *
 * `isLocale`, `cookieName` and `cookieMaxAge` are passed in from the Paraglide
 * runtime rather than imported: the cookie this writes and the cookie the
 * framework reads must be the same cookie by construction, and a literal
 * 'av_locale' in here is how those two drift apart.
 */
export function localeChoice(args: {
	readonly method: string;
	readonly url: URL;
	readonly isLocale: (value: unknown) => boolean;
	readonly cookieName: string;
	readonly cookieMaxAge: number;
}): LocaleChoice | null {
	const chosen = args.url.searchParams.get(LOCALE_PARAM);
	// GET ONLY. A 303 on a POST would discard a contributor's message body, and
	// losing words somebody has already typed is the one unforgivable failure in
	// this product (IDEA.md §6).
	if (args.method !== 'GET' || chosen === null || !args.isLocale(chosen)) return null;

	const target = new URL(args.url);
	target.searchParams.delete(LOCALE_PARAM);

	const cookie: LocaleCookie = {
		name: args.cookieName,
		value: chosen,
		options: {
			path: '/',
			maxAge: args.cookieMaxAge,
			sameSite: 'lax',
			httpOnly: false,
			secure: args.url.protocol === 'https:'
		}
	};

	return {
		location: `${target.pathname}${target.search}`,
		locale: chosen,
		cookie,
		setCookie: serialiseCookie(cookie)
	};
}
