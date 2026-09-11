/**
 * Run:  node --import ./tools/web-test-loader.mjs --test 'web/src/**\/*.test.mts'
 *
 * The language switch is a link, so its href is the whole mechanism. Two things
 * can go wrong with it and both are silent: losing the no-JS picker's
 * `?prompt_id=` (the contributor's chosen anchor, and with it the open boxes),
 * and stacking `?locale=` parameters until the URL is a history of every tap.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { LOCALE_PARAM, localeChoice, localeHref } from './localeChoice.ts';
import { cookieMaxAge, cookieName, extractLocaleFromRequest, isLocale } from '$lib/paraglide/runtime.js';

const at = (href: string) => {
	const url = new URL(href, 'https://example.invalid');
	return { pathname: url.pathname, search: url.search };
};

test('the href is relative and keeps the path that carries the token', () => {
	assert.equal(localeHref(at('/c/abc123'), 'hi'), '/c/abc123?locale=hi');
});

test('the no-JS picker’s anchor survives a language switch', () => {
	assert.equal(
		localeHref(at('/c/abc123?prompt_id=anchor.showed_up'), 'hi'),
		'/c/abc123?prompt_id=anchor.showed_up&locale=hi'
	);
});

test('switching twice does not stack parameters', () => {
	const once = localeHref(at('/c/abc123'), 'hi');
	const twice = localeHref(at(once), 'en');
	assert.equal(twice, '/c/abc123?locale=en');
	assert.equal(new URL(twice, 'https://example.invalid').searchParams.getAll(LOCALE_PARAM).length, 1);
});

/* ── the server half: one tap becomes a cookie ──────────────────────────── */

const choose = (method: string, href: string) =>
	localeChoice({ method, url: new URL(href), isLocale, cookieName, cookieMaxAge });

test('a tap sets the cookie the framework actually reads, and consumes the parameter', () => {
	const choice = choose('GET', 'https://av.example/c/TOKEN?prompt_id=anchor.said&locale=hi');
	assert.ok(choice);
	assert.equal(choice.location, '/c/TOKEN?prompt_id=anchor.said');
	assert.match(choice.setCookie, new RegExp(`^${cookieName}=hi;`));
	assert.match(choice.setCookie, /SameSite=Lax/);
	assert.match(choice.setCookie, /Secure/);
	// Not HttpOnly: the client runtime reads this cookie too.
	assert.doesNotMatch(choice.setCookie, /HttpOnly/i);
});

test('no Secure over http, so the switch works in dev', () => {
	const choice = choose('GET', 'http://localhost:5173/c/TOKEN?locale=hi');
	assert.ok(choice);
	assert.doesNotMatch(choice.setCookie, /Secure/);
});

test('a POST is never redirected — that would discard a message body', () => {
	assert.equal(choose('POST', 'https://av.example/c/TOKEN?locale=hi'), null);
});

test('an unknown or absent locale is left alone', () => {
	assert.equal(choose('GET', 'https://av.example/c/TOKEN?locale=zz'), null);
	assert.equal(choose('GET', 'https://av.example/c/TOKEN?locale='), null);
	assert.equal(choose('GET', 'https://av.example/c/TOKEN'), null);
});

/* ── and hi.json is now reachable, through the real runtime ─────────────── */

const resolveFor = (headers: Record<string, string>) =>
	extractLocaleFromRequest(new Request('https://av.example/c/TOKEN', { headers }));

test('the cookie the switch writes resolves to Hindi', () => {
	assert.equal(resolveFor({ cookie: `${cookieName}=hi` }), 'hi');
});

test('Accept-Language is a hint that the cookie overrides', () => {
	assert.equal(resolveFor({ 'accept-language': 'hi-IN,hi;q=0.9,en;q=0.5' }), 'hi');
	assert.equal(resolveFor({ cookie: `${cookieName}=en`, 'accept-language': 'hi-IN,hi;q=0.9' }), 'en');
});

test('a first-time visitor with nothing to go on still gets English, not an error', () => {
	assert.equal(resolveFor({}), 'en');
});

/* ── the hook, driven as a request rather than as a pure function ───────── */

/**
 * WHY THIS SECTION EXISTS.
 *
 * Everything above passed while the switch was completely dead for every
 * contributor with JavaScript on — the URL sat at `?locale=hi`, `<html lang>`
 * stayed `en`, and the switch went on offering हिन्दी. `localeChoice()` was
 * right the whole time; what was wrong was what happened to its answer on the
 * way out of the hook. A test that only ever calls the pure function cannot see
 * that, so these drive `handle` itself with the two request shapes Kit actually
 * delivers, and check the property that matters in each: the cookie leaves the
 * building.
 */

import { isRedirect } from '@sveltejs/kit';
import type { RequestEvent } from '@sveltejs/kit';
import { readFileSync } from 'node:fs';
import { handleLocaleChoice, handleSecrecy } from '../../../hooks.server.ts';

const HREF = 'https://av.example/c/TOKEN123';

/**
 * `handle` itself cannot be called from here: `sequence()` reads Kit's internal
 * per-request store, which only exists inside a live request. So the two hooks
 * that decide this are composed in the same order the sequence composes them —
 * `handleSecrecy` outside, `handleLocaleChoice` inside — and given the smallest
 * event they actually touch, plus a record of what was written to `cookies`.
 */
const drive = async (
	href: string,
	{ method = 'GET', isDataRequest = false }: { method?: string; isDataRequest?: boolean } = {}
) => {
	const written: Array<{ name: string; value: string; options: Record<string, unknown> }> = [];
	let rendered = false;
	const event = {
		url: new URL(href),
		request: new Request(href, { method }),
		isDataRequest,
		locals: {} as Record<string, unknown>,
		cookies: {
			get: () => undefined,
			set: (name: string, value: string, options: Record<string, unknown>) => {
				written.push({ name, value, options });
			}
		}
	};
	/** Stands in for the rest of the chain and the page render. */
	const render = () => {
		rendered = true;
		return new Response('<html lang="en"></html>', { headers: { 'content-type': 'text/html' } });
	};
	// The fake event carries only the four fields these two hooks read; the cast
	// is the seam, and anything else they touch fails loudly rather than quietly.
	const asEvent = event as unknown as RequestEvent;
	const chain = (e: RequestEvent) => handleLocaleChoice({ event: e, resolve: render });
	try {
		const response = await handleSecrecy({ event: asEvent, resolve: chain });
		return { response, written, rendered, thrown: null as unknown };
	} catch (thrown) {
		return { response: null, written, rendered, thrown };
	}
};

test('a document tap answers 303, sets the cookie, and drops the parameter', async () => {
	const { response, rendered } = await drive(`${HREF}?prompt_id=anchor.said&locale=hi`);
	assert.ok(response);
	assert.equal(response.status, 303);
	assert.equal(response.headers.get('location'), '/c/TOKEN123?prompt_id=anchor.said');
	assert.match(response.headers.get('set-cookie') ?? '', new RegExp(`^${cookieName}=hi;`));
	// The page is never rendered for a tap on the switch.
	assert.equal(rendered, false);
});

test('the redirect is still inside handleSecrecy — the token must not be cached or crawled', async () => {
	const { response } = await drive(`${HREF}?locale=hi`);
	assert.ok(response);
	assert.equal(response.headers.get('cache-control'), 'no-store, private');
	assert.equal(response.headers.get('referrer-policy'), 'no-referrer');
	assert.equal(response.headers.get('x-robots-tag'), 'noindex, nofollow, noarchive');
});

test('the cookie the hook actually emits resolves the next request to Hindi', async () => {
	const { response } = await drive(`${HREF}?locale=hi`);
	const setCookie = response?.headers.get('set-cookie') ?? '';
	// Exactly what a browser would send back on the redirected GET.
	const pair = setCookie.split(';')[0];
	assert.equal(extractLocaleFromRequest(new Request(HREF, { headers: { cookie: pair } })), 'hi');
});

test('a data request writes the cookie through Kit, which is the only way it survives', async () => {
	// A hook-returned 30x on a __data.json request is rebuilt by Kit as
	// `{"type":"redirect"}` JSON and the rebuild copies no headers, so a
	// hand-written set-cookie is silently discarded. Cookies written through
	// `event.cookies` are added by Kit on the thrown-redirect path instead.
	const { thrown, written, response } = await drive(`${HREF}?locale=hi`, { isDataRequest: true });
	assert.equal(response, null);
	assert.ok(isRedirect(thrown), 'expected a thrown Kit redirect, not a hand-built Response');
	assert.equal((thrown as { status: number }).status, 303);
	assert.equal((thrown as { location: string }).location, '/c/TOKEN123');
	assert.deepEqual(written, [
		{
			name: cookieName,
			value: 'hi',
			options: { path: '/', maxAge: cookieMaxAge, sameSite: 'lax', httpOnly: false, secure: true }
		}
	]);
});

test('a POST carrying the parameter reaches the page — a message body is never discarded', async () => {
	const { response, rendered, written } = await drive(`${HREF}?locale=hi`, { method: 'POST' });
	assert.equal(rendered, true);
	assert.equal(response?.status, 200);
	assert.equal(response?.headers.get('set-cookie'), null);
	assert.deepEqual(written, []);
});

test('an ordinary request is untouched by the switch', async () => {
	const { rendered, written } = await drive(HREF);
	assert.equal(rendered, true);
	assert.deepEqual(written, []);
});

/**
 * The other half of the same bug, and the only half no request-level test can
 * reach: without `data-sveltekit-reload` the client router never re-fetches for
 * a same-route query-string change (no server load reads `event.url`, so
 * `uses.url` is false), and the hook above is never invoked at all. There is no
 * DOM harness here, so this reads the component. Crude, and still cheaper than
 * shipping a switch that does nothing.
 */
test('the switch link forces a full-page navigation', () => {
	const source = readFileSync(new URL('./LocaleSwitch.svelte', import.meta.url), 'utf8');
	const anchor = source.slice(source.indexOf('<a'), source.indexOf('>', source.indexOf('<a')));
	assert.match(anchor, /data-sveltekit-reload/);
});
