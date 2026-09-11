/**
 * The only place the contributor flow talks to Postgres.
 *
 * `web/` has no database client dependency and this file does not add one: the
 * two calls it needs are PostgREST RPCs, which are one `fetch` each. Adding
 * `@supabase/supabase-js` to the edge bundle to POST two JSON bodies would cost
 * more than it buys, and `web/package.json` is not this milestone's file to
 * change.
 *
 * Everything reachable from here is `anon`. TECH.md §8: contributors never
 * authenticate. The capability is the opaque link secret in the URL path
 * (TECH.md §6) and it is exchanged, server-side, for exactly two things:
 * `collection_preview` (who the collection is for) and `submit_contribution`
 * (the write). The secret never reaches the browser's JS as a value we hand it —
 * it is already in the address bar, and that is the only copy.
 *
 * `.server.ts` is deliberate: SvelteKit refuses to bundle a module with
 * `.server.` in its name into client code, so the service key and the RPC
 * surface cannot leak into the page by an accidental import.
 */

import { env } from '$env/dynamic/private';
import { dev } from '$app/environment';
import { log } from '$lib/log';

/** The link is gone: never minted, revoked, expired, full, or the collection has moved on. */
export class LinkUnavailable extends Error {
	constructor() {
		super('link unavailable');
		this.name = 'LinkUnavailable';
	}
}

/** Burst control fired (TECH.md §6, `app.resolve_link` errcode 53400). */
export class TooManySubmissions extends Error {
	constructor() {
		super('too many submissions');
		this.name = 'TooManySubmissions';
	}
}

/** Anything else: network, misconfiguration, Postgres down. */
export class RpcFailed extends Error {
	constructor(readonly status: number) {
		super(`rpc failed with status ${status}`);
		this.name = 'RpcFailed';
	}
}

interface PostgrestError {
	code?: string;
	message?: string;
}

function configured(): { url: string; key: string } | null {
	const url = env.SUPABASE_URL?.replace(/\/+$/, '');
	const key = env.SUPABASE_ANON_KEY;
	if (!url || !key) return null;
	return { url, key };
}

/**
 * POST /rest/v1/rpc/<fn>.
 *
 * NOTHING FROM `args` IS EVER LOGGED (TECH.md §6). `args` carries message
 * bodies and the link secret; the only things that reach the logger here are
 * the function name and a status code. `$lib/log` will throw in dev if anyone
 * later tries to pass a body field through it, which is the backstop.
 */
async function rpc<T>(fn: string, args: Record<string, unknown>): Promise<T> {
	const cfg = configured();
	if (!cfg) throw new RpcFailed(503);

	let response: Response;
	try {
		response = await fetch(`${cfg.url}/rest/v1/rpc/${fn}`, {
			method: 'POST',
			headers: {
				apikey: cfg.key,
				authorization: `Bearer ${cfg.key}`,
				'content-type': 'application/json',
				accept: 'application/json'
			},
			body: JSON.stringify(args)
		});
	} catch {
		log('error', 'rpc_unreachable', { fn });
		throw new RpcFailed(0);
	}

	if (response.ok) return (await response.json()) as T;

	let code: string | undefined;
	try {
		code = ((await response.json()) as PostgrestError).code;
	} catch {
		/* a non-JSON error body tells us nothing extra; the status carries it */
	}
	log('warn', 'rpc_rejected', { fn, status: response.status, pg_code: code ?? '' });

	// 42501 is the single indistinguishable "link unavailable" that
	// app.resolve_link raises for no-such-link, revoked, expired and full — kept
	// indistinguishable on purpose so the endpoint is not a guessing oracle.
	if (code === '42501' || response.status === 403) throw new LinkUnavailable();
	if (code === '53400' || response.status === 429) throw new TooManySubmissions();
	throw new RpcFailed(response.status);
}

/* ── collection_preview ─────────────────────────────────────────────────── */

export interface CollectionPreview {
	/**
	 * `collection.id`. Not a secret: it is what media descriptors are bound to
	 * (`$lib/server/media/tickets.ts`), so a photo uploaded under one link cannot
	 * be attached to a message written under another.
	 */
	collectionId: string;
	recipientName: string;
	recipientLocale: string;
	occasion: string;
	/**
	 * The recipient-local date the reveal happens on, `YYYY-MM-DD`.
	 *
	 * NOT RETURNED BY `collection_preview` TODAY — the RPC currently exposes
	 * `deadline_at` and not `reveal_local_date` (supabase/migrations/0003). It
	 * is read optimistically so that adding one line to that function's
	 * `jsonb_build_object` lights the date line up with no change here, and the
	 * header degrades to the name alone until then.
	 */
	revealLocalDate: string | null;
	/**
	 * The organizer's display name — the person who is collecting these and who
	 * reads every message before the day.
	 *
	 * NOT RETURNED BY `collection_preview` TODAY either: the function selects the
	 * recipient's `person` row and nothing else, so this needs
	 * `person.display_name` for `collection.organizer_person_id` added to its
	 * `jsonb_build_object` (supabase/migrations/0003). Read optimistically for the
	 * same reason as the date above.
	 *
	 * It is a NAME AND ONLY A NAME. Nothing about the organizer's account, address
	 * or whether they are the recipient reaches this surface — /c is
	 * unauthenticated (TECH.md §8) and a preview is a capability anybody holding
	 * the link has.
	 *
	 * Until that line lands, the disclosure that a human reads every message still
	 * renders; it just cannot say whose name (see `contribute_moderation_unnamed`).
	 * The disclosure itself is not optional — FEATURES.md §4.6 and the moderation
	 * the organizer is promised are the contributor's business too.
	 */
	organizerName: string | null;
	/** DB anchor ids in `public.prompt.ordinal` order. Never sentinels. */
	offeredAnchorIds: string[];
}

interface PreviewRow {
	collection_id?: unknown;
	recipient_name?: unknown;
	recipient_locale?: unknown;
	occasion?: unknown;
	reveal_local_date?: unknown;
	organizer_name?: unknown;
	prompts?: unknown;
}

export async function collectionPreview(secret: string): Promise<CollectionPreview> {
	if (!configured()) return devPreview();

	const row = await rpc<PreviewRow>('collection_preview', { p_secret: secret });
	const prompts = Array.isArray(row.prompts) ? row.prompts : [];

	return {
		collectionId: typeof row.collection_id === 'string' ? row.collection_id : '',
		recipientName: typeof row.recipient_name === 'string' ? row.recipient_name : '',
		recipientLocale: typeof row.recipient_locale === 'string' ? row.recipient_locale : 'en',
		occasion: typeof row.occasion === 'string' ? row.occasion : 'birthday',
		revealLocalDate: typeof row.reveal_local_date === 'string' ? row.reveal_local_date : null,
		organizerName:
			typeof row.organizer_name === 'string' && row.organizer_name.trim().length > 0
				? row.organizer_name
				: null,
		offeredAnchorIds: prompts
			.map((p) => (p as { id?: unknown }).id)
			.filter((id): id is string => typeof id === 'string')
	};
}

/* ── submit_contribution ────────────────────────────────────────────────── */

export interface MediaRef {
	r2_key: string;
	mime: string;
	byte_size: number;
}

export interface SubmitInput {
	secret: string;
	/** A DB anchor id. `submit_contribution` rejects anything that is not one. */
	promptId: string;
	whatHappened: string;
	whyItMattered: string;
	authorDisplayName: string;
	authorTimezone: string | null;
	bodyLang: string;
	media: MediaRef[];
}

/**
 * Returns the receipt secret. FEATURES.md §3.1's tenth correction: the
 * contributor has no account and no other way back in, so this string is the
 * entire mechanism behind `consent_author_revocable`. It is returned once and
 * only its hash is stored.
 *
 * NO SPECIFICITY CHECK HAPPENS HERE OR IN THE DATABASE. The nudge is a client
 * concern by design (PROMPTS.md §4, and the comment on the SQL function says so
 * too) — a server-side check would be a block, and a block is a lost message.
 */
export async function submitContribution(input: SubmitInput): Promise<{ receiptSecret: string }> {
	if (!configured()) return devSubmit();

	const row = await rpc<{ item_id?: string; receipt_secret?: string }>('submit_contribution', {
		p_secret: input.secret,
		p_prompt_id: input.promptId,
		p_what_happened: input.whatHappened,
		p_why_it_mattered: input.whyItMattered,
		p_author_display_name: input.authorDisplayName,
		p_author_timezone: input.authorTimezone,
		p_body_lang: input.bodyLang,
		p_media: input.media
	});

	log('info', 'contribution_submitted', {
		prompt_id: input.promptId,
		body_lang: input.bodyLang,
		has_media: input.media.length > 0
	});

	return { receiptSecret: row.receipt_secret ?? '' };
}

/** `revoke_by_receipt` returns a plain boolean, never raising, so it is not a probe. */
export async function revokeByReceipt(receiptSecret: string): Promise<boolean> {
	if (!configured()) return true;
	const result = await rpc<boolean>('revoke_by_receipt', { p_receipt_secret: receiptSecret });
	log('info', 'contribution_revoked', { matched: result === true });
	return result === true;
}

/* ── no database in the loop ────────────────────────────────────────────── */

/**
 * `supabase status` is not guaranteed to be up on a contributor-flow branch,
 * and this surface has to be walkable without it — it is the one TECH.md §10
 * calls "the surface that decides whether the product works", so it needs to be
 * looked at far more often than the database needs to be running.
 *
 * Refused outside dev: in production an unset `SUPABASE_URL` is a broken deploy,
 * and a stub that quietly accepts a real contributor's message and drops it on
 * the floor is the worst failure this flow could have.
 */
function devPreview(): CollectionPreview {
	if (!dev) throw new RpcFailed(503);
	log('warn', 'rpc_unconfigured_dev_stub', { fn: 'collection_preview' });
	return {
		collectionId: '00000000-0000-4000-8000-000000000000',
		recipientName: 'Ananya',
		recipientLocale: 'en',
		occasion: 'birthday',
		revealLocalDate: '2026-03-14',
		organizerName: 'Priya',
		offeredAnchorIds: [
			'anchor.showed_up',
			'anchor.good_at',
			'anchor.moment',
			'anchor.said',
			'anchor.gone_worse',
			'anchor.something_else'
		]
	};
}

function devSubmit(): { receiptSecret: string } {
	if (!dev) throw new RpcFailed(503);
	log('warn', 'rpc_unconfigured_dev_stub', { fn: 'submit_contribution' });
	return { receiptSecret: 'dev-receipt-not-a-real-secret' };
}
