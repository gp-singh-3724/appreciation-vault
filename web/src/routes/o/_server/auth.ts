/**
 * Organizer authentication — Supabase Auth (GoTrue), PKCE, server-side.
 *
 * TECH.md §2: "Google Sign-In + email fallback. Contributors need no account at
 * all." Both halves matter. This file is the ONLY place in the web app that
 * issues a credential, and it is reachable only under /o. Nothing under /c
 * (contributor) or /v (read-only vault) touches it, and it must stay that way:
 * FEATURES.md §4.5 and STRATEGY.md §4 both hang on the contributor never being
 * asked to sign in.
 *
 * Why hand-rolled rather than @supabase/ssr: the web package deliberately has no
 * Supabase dependency (see web/package.json), and GoTrue's PKCE flow is four
 * plain HTTP calls. The token never leaves the server except as an httpOnly
 * cookie, which is the property that matters.
 *
 * PKCE rather than implicit: the implicit flow returns the access token in the
 * URL fragment, which means the token exists in the browser's history and can
 * only be picked up by client JavaScript. With PKCE the code arrives as a query
 * parameter on a server-rendered request, is exchanged server-side, and the
 * tokens are written straight into httpOnly cookies — no token ever reaches a
 * script, and the session survives a page load with JS disabled.
 */
import type { Cookies, RequestEvent } from '@sveltejs/kit';
import { redirect } from '@sveltejs/kit';
import { log } from '$lib/log';
import type { SupabaseConfig } from './config';

/* ------------------------------------------------------------------------ */
/* Cookies                                                                    */
/* ------------------------------------------------------------------------ */

/**
 * Scoped to /o. The contributor surface and the read-only web vault are served
 * from the same origin and must never receive these on a request; `path` is the
 * cheapest possible enforcement of that.
 */
const COOKIE_PATH = '/o';

const ACCESS = 'av_o_at';
const REFRESH = 'av_o_rt';
const EXPIRES = 'av_o_exp';
const VERIFIER = 'av_o_pkce';
const PERSON = 'av_o_pid';
/** Where to land after the round trip. A path only — never an absolute URL. */
const RETURN_TO = 'av_o_next';

interface CookieOptions {
	path: string;
	httpOnly: boolean;
	sameSite: 'lax';
	secure: boolean;
	maxAge?: number;
}

function options(secure: boolean, maxAge?: number): CookieOptions {
	return { path: COOKIE_PATH, httpOnly: true, sameSite: 'lax', secure, maxAge };
}

/** Thirty days. Refresh-token rotation is on (`config.toml [auth]`), so this is a floor, not a lifetime. */
const REFRESH_MAX_AGE = 60 * 60 * 24 * 30;
/** Ten minutes is far longer than a redirect to Google takes and far shorter than a shared machine is left open. */
const PKCE_MAX_AGE = 60 * 10;

export interface Session {
	readonly accessToken: string;
	readonly refreshToken: string;
	/** Unix seconds. */
	readonly expiresAt: number;
}

export function readSession(cookies: Cookies): Session | null {
	const accessToken = cookies.get(ACCESS);
	const refreshToken = cookies.get(REFRESH);
	const expiresAt = Number(cookies.get(EXPIRES));
	if (!accessToken || !refreshToken || !Number.isFinite(expiresAt)) return null;
	return { accessToken, refreshToken, expiresAt };
}

function writeSession(cookies: Cookies, session: Session, secure: boolean): void {
	cookies.set(ACCESS, session.accessToken, options(secure, REFRESH_MAX_AGE));
	cookies.set(REFRESH, session.refreshToken, options(secure, REFRESH_MAX_AGE));
	cookies.set(EXPIRES, String(session.expiresAt), options(secure, REFRESH_MAX_AGE));
}

export function clearSession(cookies: Cookies): void {
	for (const name of [ACCESS, REFRESH, EXPIRES, VERIFIER, PERSON, RETURN_TO]) {
		cookies.delete(name, { path: COOKIE_PATH });
	}
}

export function readPersonId(cookies: Cookies): string | null {
	return cookies.get(PERSON) ?? null;
}

export function writePersonId(cookies: Cookies, personId: string, secure: boolean): void {
	cookies.set(PERSON, personId, options(secure, REFRESH_MAX_AGE));
}

/* ------------------------------------------------------------------------ */
/* PKCE                                                                       */
/* ------------------------------------------------------------------------ */

function base64url(bytes: Uint8Array): string {
	let binary = '';
	for (const byte of bytes) binary += String.fromCharCode(byte);
	return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** RFC 7636 §4.1 — 43..128 characters from the unreserved set. 32 random bytes gives 43. */
function mintVerifier(): string {
	return base64url(crypto.getRandomValues(new Uint8Array(32)));
}

async function challengeFor(verifier: string): Promise<string> {
	const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
	return base64url(new Uint8Array(digest));
}

/* ------------------------------------------------------------------------ */
/* Starting a sign-in                                                         */
/* ------------------------------------------------------------------------ */

/**
 * `redirect_to` must be an absolute URL on this origin and must be present in
 * `additional_redirect_urls`. It is built from the request's own origin rather
 * than from configuration so that preview deployments work without a second
 * environment variable — GoTrue rejects anything not allow-listed, so this is
 * not an open redirect.
 */
export function callbackUrl(event: RequestEvent): string {
	return new URL('/o/auth/callback', event.url.origin).toString();
}

/**
 * Only same-origin, /o-scoped paths are ever stored. An absolute URL here would
 * turn the sign-in page into an open redirector.
 *
 * A path MAY carry a query string, and one route depends on it:
 * `/o/account/claim?token=…` is where the reveal page sends a recipient who
 * has never signed in. They go out through /o/signin and come back through
 * /o/auth/callback, and the token has to survive that round trip or the
 * claim lands on an empty form. It travels in this httpOnly cookie, never in
 * the sign-in URL and never in GoTrue's `redirect_to`.
 */
export function rememberReturnTo(cookies: Cookies, path: string, secure: boolean): void {
	cookies.set(RETURN_TO, safeReturnTo(path), options(secure, PKCE_MAX_AGE));
}

export function takeReturnTo(cookies: Cookies): string {
	const value = cookies.get(RETURN_TO);
	cookies.delete(RETURN_TO, { path: COOKIE_PATH });
	return value ? safeReturnTo(value) : '/o';
}

/**
 * Read it WITHOUT consuming it. /o/signin needs to know who is signing in —
 * a recipient on her way to the claim page reads a different screen from an
 * organizer (`$lib/recipient.ts`, `isClaimReturnTo`) — and the round trip
 * through GoTrue still has to find the value afterwards, which `takeReturnTo`
 * would have deleted.
 *
 * The caller gets a path that is already `safeReturnTo`-narrowed, and the value
 * may carry the reveal secret in its query string: classify it, never log it
 * and never render it.
 */
export function peekReturnTo(cookies: Cookies): string | null {
	const value = cookies.get(RETURN_TO);
	return value ? safeReturnTo(value) : null;
}

/**
 * `/o`, or a path under it, with an optional same-URL query string. Anything
 * with a scheme, a host, or a protocol-relative `//` is replaced by `/o`.
 */
function safeReturnTo(value: string): string {
	if (value === '/o') return value;
	if (!value.startsWith('/o/') && !value.startsWith('/o?')) return '/o';
	if (value.startsWith('//')) return '/o';
	return value;
}

/** Builds the Google authorize URL and stashes the PKCE verifier. */
export async function beginGoogleSignIn(
	event: RequestEvent,
	config: SupabaseConfig
): Promise<string> {
	const verifier = mintVerifier();
	event.cookies.set(VERIFIER, verifier, options(event.url.protocol === 'https:', PKCE_MAX_AGE));

	const authorize = new URL(`${config.url}/auth/v1/authorize`);
	authorize.searchParams.set('provider', 'google');
	authorize.searchParams.set('redirect_to', callbackUrl(event));
	authorize.searchParams.set('code_challenge', await challengeFor(verifier));
	authorize.searchParams.set('code_challenge_method', 's256');
	return authorize.toString();
}

export class SignInFailed extends Error {
	constructor(readonly reason: 'email_rejected' | 'rate_limited' | 'exchange_failed' | 'network') {
		super(reason);
		this.name = 'SignInFailed';
	}
}

/**
 * Email magic link. GoTrue's `/otp` takes `redirect_to` on the query string and
 * the PKCE challenge in the body — the same shape supabase-js uses.
 *
 * The response is deliberately not distinguished between "we sent one" and "no
 * such account": `create_user` is true, so both cases send mail, and an
 * enumerable difference would leak whether an address has an account here.
 */
export async function beginMagicLink(
	event: RequestEvent,
	config: SupabaseConfig,
	email: string
): Promise<void> {
	const verifier = mintVerifier();
	event.cookies.set(VERIFIER, verifier, options(event.url.protocol === 'https:', PKCE_MAX_AGE));

	const endpoint = new URL(`${config.url}/auth/v1/otp`);
	endpoint.searchParams.set('redirect_to', callbackUrl(event));

	let response: Response;
	try {
		response = await event.fetch(endpoint, {
			method: 'POST',
			headers: {
				apikey: config.anonKey,
				'content-type': 'application/json'
			},
			body: JSON.stringify({
				email,
				create_user: true,
				code_challenge: await challengeFor(verifier),
				code_challenge_method: 's256'
			})
		});
		/* c8 ignore next 4 -- network failure path */
	} catch {
		log('warn', 'organizer_magic_link_network_error', {});
		throw new SignInFailed('network');
	}

	if (response.ok) {
		// TECH.md §6 — never the address itself. Presence and outcome only.
		log('info', 'organizer_magic_link_sent', { ok: true });
		return;
	}
	log('warn', 'organizer_magic_link_rejected', { status: response.status });
	throw new SignInFailed(response.status === 429 ? 'rate_limited' : 'email_rejected');
}

/* ------------------------------------------------------------------------ */
/* Finishing a sign-in, and keeping it alive                                  */
/* ------------------------------------------------------------------------ */

interface TokenResponse {
	access_token?: string;
	refresh_token?: string;
	expires_in?: number;
	user?: { id?: string; email?: string; user_metadata?: Record<string, unknown> };
}

function sessionFrom(body: TokenResponse): Session | null {
	if (!body.access_token || !body.refresh_token) return null;
	const lifetime = typeof body.expires_in === 'number' ? body.expires_in : 3600;
	return {
		accessToken: body.access_token,
		refreshToken: body.refresh_token,
		expiresAt: Math.floor(Date.now() / 1000) + lifetime
	};
}

export interface ExchangeResult {
	readonly session: Session;
	readonly authUserId: string;
	/** Whatever the provider gave us. Used only to seed the organizer's own display name. */
	readonly suggestedName: string | null;
}

/** Exchanges the one-time code for a session and writes the cookies. */
export async function completeSignIn(
	event: RequestEvent,
	config: SupabaseConfig,
	code: string
): Promise<ExchangeResult> {
	const verifier = event.cookies.get(VERIFIER);
	event.cookies.delete(VERIFIER, { path: COOKIE_PATH });
	if (!verifier) throw new SignInFailed('exchange_failed');

	const endpoint = new URL(`${config.url}/auth/v1/token`);
	endpoint.searchParams.set('grant_type', 'pkce');

	let response: Response;
	try {
		response = await event.fetch(endpoint, {
			method: 'POST',
			headers: { apikey: config.anonKey, 'content-type': 'application/json' },
			body: JSON.stringify({ auth_code: code, code_verifier: verifier })
		});
		/* c8 ignore next 3 -- network failure path */
	} catch {
		throw new SignInFailed('network');
	}
	if (!response.ok) {
		log('warn', 'organizer_code_exchange_failed', { status: response.status });
		throw new SignInFailed('exchange_failed');
	}

	const body = (await response.json()) as TokenResponse;
	const session = sessionFrom(body);
	if (!session || !body.user?.id) throw new SignInFailed('exchange_failed');

	writeSession(event.cookies, session, event.url.protocol === 'https:');

	const metadata = body.user.user_metadata ?? {};
	const rawName = metadata.full_name ?? metadata.name;
	return {
		session,
		authUserId: body.user.id,
		suggestedName: typeof rawName === 'string' && rawName.trim() ? rawName.trim() : null
	};
}

/** Refresh a minute early, so a request never starts with a token that expires mid-flight. */
const REFRESH_MARGIN_SECONDS = 60;

/**
 * Returns a usable access token, refreshing first if the current one is about to
 * expire. Returns null if the session is gone — the caller redirects to sign-in.
 */
export async function liveAccessToken(
	event: RequestEvent,
	config: SupabaseConfig
): Promise<string | null> {
	const current = readSession(event.cookies);
	if (!current) return null;
	if (current.expiresAt - REFRESH_MARGIN_SECONDS > Math.floor(Date.now() / 1000)) {
		return current.accessToken;
	}

	const endpoint = new URL(`${config.url}/auth/v1/token`);
	endpoint.searchParams.set('grant_type', 'refresh_token');

	let response: Response;
	try {
		response = await event.fetch(endpoint, {
			method: 'POST',
			headers: { apikey: config.anonKey, 'content-type': 'application/json' },
			body: JSON.stringify({ refresh_token: current.refreshToken })
		});
		/* c8 ignore next 3 -- network failure path */
	} catch {
		return null;
	}
	if (!response.ok) {
		clearSession(event.cookies);
		log('info', 'organizer_session_expired', { status: response.status });
		return null;
	}

	const refreshed = sessionFrom((await response.json()) as TokenResponse);
	if (!refreshed) {
		clearSession(event.cookies);
		return null;
	}
	writeSession(event.cookies, refreshed, event.url.protocol === 'https:');
	return refreshed.accessToken;
}

/** Signs the request out of the organizer surface, or redirects to sign in. */
export async function requireAccessToken(
	event: RequestEvent,
	config: SupabaseConfig
): Promise<string> {
	const token = await liveAccessToken(event, config);
	if (token) return token;
	// Path AND query: see rememberReturnTo — the claim page's token lives in
	// the query, and dropping it here is what would lose it.
	rememberReturnTo(
		event.cookies,
		event.url.pathname + event.url.search,
		event.url.protocol === 'https:'
	);
	redirect(303, '/o/signin');
}
