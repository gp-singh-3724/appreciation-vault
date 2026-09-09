/**
 * The shape of every response the contributor's browser gets, and the small
 * number of checks that run before any handler body does.
 *
 * ── The error envelope ────────────────────────────────────────────────────
 *
 * `{ error: { code, retry_after? } }` and nothing else. No `message`, no
 * `detail`, no echo of what was sent.
 *
 * That is not minimalism for its own sake. A submission body is message content
 * (TECH.md §6), and the single most common way content leaks is a validation
 * error that helpfully quotes the offending value back — into a browser
 * console, a Sentry breadcrumb, a screenshot in a support ticket. The client
 * has the value already; it does not need us to repeat it.
 *
 * `code` is a stable machine string. The human sentence beside it is the UI's
 * job, in the contributor's language, from the translated resources.
 */

import { log } from '$lib/log';

export type ApiErrorCode =
	/** Malformed JSON, wrong content type, or a payload that failed validation. */
	| 'bad_request'
	/** No session token, or one that is expired, forged or for another link. */
	| 'unauthorized'
	/**
	 * The link does not resolve. Deliberately indistinguishable from revoked,
	 * expired and full — 0003_functions.sql raises one error for all four,
	 * because distinguishing them turns the endpoint into an oracle.
	 */
	| 'link_unavailable'
	/** Rate limited. Carries `retry_after` in whole seconds. */
	| 'too_many_requests'
	/** Well-formed, but the database refused it (unknown anchor, empty field). */
	| 'rejected'
	/** Media is not configured on this deployment. */
	| 'media_unavailable'
	/** The upload does not match the ticket it was issued against. */
	| 'upload_invalid'
	/** Anything unexpected. */
	| 'server_error';

const STATUS: Record<ApiErrorCode, number> = {
	bad_request: 400,
	unauthorized: 401,
	link_unavailable: 404,
	too_many_requests: 429,
	rejected: 422,
	media_unavailable: 503,
	upload_invalid: 422,
	server_error: 500
};

export class ApiError extends Error {
	readonly code: ApiErrorCode;
	readonly retryAfter?: number;

	constructor(code: ApiErrorCode, retryAfter?: number) {
		super(code);
		this.name = 'ApiError';
		this.code = code;
		this.retryAfter = retryAfter;
	}
}

/**
 * Every API response is `no-store`. These bodies carry link previews, receipt
 * secrets and signed media grants; none of it may sit in a shared cache, and
 * `hooks.server.ts` only covers `/c` and `/v`.
 */
function baseHeaders(): Headers {
	const headers = new Headers({
		'content-type': 'application/json; charset=utf-8',
		'cache-control': 'no-store, private',
		'referrer-policy': 'no-referrer',
		'x-robots-tag': 'noindex, nofollow, noarchive',
		'x-content-type-options': 'nosniff'
	});
	return headers;
}

export function json(body: unknown, status = 200): Response {
	return new Response(JSON.stringify(body), { status, headers: baseHeaders() });
}

export function errorResponse(error: ApiError): Response {
	const headers = baseHeaders();
	if (error.retryAfter !== undefined) {
		headers.set('retry-after', String(Math.max(1, Math.ceil(error.retryAfter))));
	}
	const payload: { error: { code: ApiErrorCode; retry_after?: number } } = {
		error: { code: error.code }
	};
	if (error.retryAfter !== undefined) {
		payload.error.retry_after = Math.max(1, Math.ceil(error.retryAfter));
	}
	return new Response(JSON.stringify(payload), { status: STATUS[error.code], headers });
}

/**
 * Wraps a handler so no unexpected throw can reach the client as a stack trace
 * — and, more to the point, so no thrown value carrying a body field can be
 * serialised into a response or a log line.
 */
export async function handle(event: string, fn: () => Promise<Response>): Promise<Response> {
	try {
		return await fn();
	} catch (thrown) {
		if (thrown instanceof ApiError) {
			log('info', `${event}.refused`, { code: thrown.code });
			return errorResponse(thrown);
		}
		// Deliberately not `String(thrown)`: an exception raised while validating
		// a submission can carry the submission.
		log('error', `${event}.failed`, {
			kind: thrown instanceof Error ? thrown.name : typeof thrown
		});
		return errorResponse(new ApiError('server_error'));
	}
}

/* ── request checks ───────────────────────────────────────────────────────── */

/** 64 KiB. A message is text; a photo goes to R2, never through this app. */
const MAX_BODY_BYTES = 64 * 1024;

/**
 * Same-origin check for JSON writes.
 *
 * SvelteKit's built-in CSRF protection covers form-encoded POSTs only, and
 * these endpoints take JSON. A cross-site `fetch` cannot set `content-type:
 * application/json` without a preflight, so this is belt and braces — but the
 * belt is one browser bug away and the endpoint writes into someone's vault.
 */
export function requireSameOrigin(request: Request, url: URL): void {
	const origin = request.headers.get('origin');
	// A same-origin `fetch` always sends Origin on POST. Its absence means a
	// client we do not control, so refuse rather than guess.
	if (origin === null || origin !== url.origin) throw new ApiError('bad_request');
}

export async function readJson(request: Request): Promise<unknown> {
	const contentType = request.headers.get('content-type') ?? '';
	if (!contentType.toLowerCase().startsWith('application/json')) {
		throw new ApiError('bad_request');
	}

	const declared = request.headers.get('content-length');
	if (declared !== null && Number(declared) > MAX_BODY_BYTES) {
		throw new ApiError('bad_request');
	}

	const raw = await request.arrayBuffer();
	if (raw.byteLength > MAX_BODY_BYTES) throw new ApiError('bad_request');

	try {
		return JSON.parse(new TextDecoder().decode(raw)) as unknown;
	} catch {
		throw new ApiError('bad_request');
	}
}

/**
 * The scoped session token, from `Authorization: Bearer` or `X-AV-Session`.
 *
 * Never from the URL and never from a cookie. Not the URL because a token in a
 * path or query string ends up in referrers, browser history and any log that
 * records paths. Not a cookie because a contributor can legitimately hold two
 * collection links at once — a shared family device, two tabs — and one cookie
 * per origin would silently make the second link overwrite the first.
 */
export function bearerToken(request: Request): string {
	const header = request.headers.get('authorization');
	if (header && /^Bearer /i.test(header)) {
		const token = header.slice(7).trim();
		if (token.length > 0) return token;
	}
	const alternate = request.headers.get('x-av-session');
	if (alternate && alternate.trim().length > 0) return alternate.trim();
	throw new ApiError('unauthorized');
}
