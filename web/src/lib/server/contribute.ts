/**
 * The contributor path, end to end. Routes under `src/routes/api` are thin
 * wrappers around these two functions.
 *
 * FEATURES.md §1.2, STRATEGY.md §4: THERE IS NO AI ANYWHERE IN THIS FLOW. No
 * drafting, no polishing, no suggestion, no rewrite, no scoring. Nothing in
 * this file or anything it calls sends a message body anywhere except to
 * `public.submit_contribution`.
 *
 * TECH.md §8: the contributor never authenticates. There is no account, no
 * sign-in, no email verification, and no place where one could be inserted
 * without breaking the growth loop outright.
 */

import { log } from '$lib/log';
import { correlationId } from './crypto';
import type { ServerConfig } from './env';
import { ApiError } from './http';
import type { IdempotencyLookup, IdempotencyStore } from './idempotency';
import { commitAfterSubmit, type MediaCommitter } from './media/commit';
import { openMediaDescriptor, type OpenedDescriptor } from './media/tickets';
import {
	CollectionPreview,
	MAX_MEDIA_PER_ITEM,
	SubmitRequest,
	SubmitResult,
	SubmitRpcArgs
} from './schemas';
import { mintSession, type ContributorSession } from './session';
import { rpc } from './supabase';

export interface ExchangeResult {
	readonly token: string;
	readonly expiresAt: Date;
	readonly preview: CollectionPreview;
}

/**
 * Step one of every contributor visit: resolve the opaque link secret and hand
 * back a short-lived scoped token plus everything the page needs to render.
 *
 * `collection_preview()` calls `app.resolve_link(secret, false)` — `p_consume`
 * is false, so previewing a link never burns a submission slot. Somebody who
 * opens the link four times and writes nothing has cost the collection nothing.
 *
 * ⚠ `public.collection_preview` is declared STABLE in `0003_functions.sql`,
 * which makes PostgREST run it in a read-only transaction — and
 * `app.resolve_link()` opens with `SELECT ... FOR UPDATE`. Against the local
 * stack this raises SQLSTATE 25006, `cannot execute SELECT FOR UPDATE in a
 * read-only transaction`, for every link including a valid one. The fix is one
 * word in a migration this milestone does not own (drop `stable`, or teach
 * `resolve_link` not to lock when `p_consume` is false); this file is written
 * against the intended behaviour and needs no change when that lands.
 */
export async function exchangeLinkSecret(
	config: ServerConfig,
	secret: string
): Promise<ExchangeResult> {
	const raw = await rpc(config, 'collection_preview', { p_secret: secret });

	const parsed = CollectionPreview.safeParse(raw);
	if (!parsed.success) {
		// Shape drift in the function, not a client error. Logged without the
		// payload: a preview carries the recipient's real name.
		log('error', 'contribute.preview_unparseable', {});
		throw new ApiError('server_error');
	}

	const { token, session } = await mintSession(config, {
		linkSecret: secret,
		collectionId: parsed.data.collection_id
	});

	log('info', 'contribute.session_minted', {
		collection_id: parsed.data.collection_id,
		link_ref: await correlationId(secret),
		// PROMPTS.md §2 — the offered set is the active anchors plus the escape
		// hatch. Logged as a presence check, never as a count shown to anyone.
		prompts_offered: parsed.data.prompts.length > 0
	});

	return { token, expiresAt: session.expiresAt, preview: parsed.data };
}

/**
 * Step two: the write.
 *
 * The link secret comes out of the session, never off the request. The op id
 * comes from the client. The RPC is called at most once per op id.
 */
export async function submitContribution(
	config: ServerConfig,
	session: ContributorSession,
	request: SubmitRequest,
	store: IdempotencyStore,
	/**
	 * Promotes the photo's `media_object` to `uploaded` once the item exists
	 * (`media/commit.ts`). `null` when this deployment has no service-role key;
	 * the outcome is logged and never fails the write.
	 */
	committer: MediaCommitter | null = null
): Promise<{ result: SubmitResult; replayed: boolean }> {
	/*
	 * THE SESSION'S `jti` IS PART OF THE KEY, AND HAS TO BE.
	 *
	 * The op id is chosen by the client and `OpId` in schemas.ts constrains only
	 * its shape — sixteen characters of [A-Za-z0-9_-] — never its entropy. A
	 * client that derives one from a timestamp, a draft id or a constant is
	 * within spec, and a collection has many contributors.
	 *
	 * Keyed on the collection alone, two contributors to the same link who
	 * happen to pick the same op id share a namespace, and the second one is
	 * served the first one's record: they get HTTP 200 with somebody else's
	 * `item_id` and, far worse, somebody else's `receipt_secret` — which is the
	 * entirety of `consent_author_revocable` (FEATURES.md §3.1) and would let
	 * them delete a message they did not write. Meanwhile their own words never
	 * reach `submit_contribution` at all, and the client tells them it was sent.
	 * Losing a message while claiming success is the worst thing this product
	 * can do.
	 *
	 * The `jti` is minted per exchange, so it makes the namespace per
	 * contributor. It does not weaken the guarantee this store exists for: the
	 * case being deduped is a retry, and a retry carries the same bearer token
	 * and therefore the same `jti`.
	 */
	const key = `${session.collectionId}:${session.jti}:${request.op_id}`;

	let claim = await store.begin(key);
	if (claim.status === 'in_flight') {
		// The contributor's own double-tap, still in flight. Give the first
		// attempt a moment and answer with its result rather than refusing — a
		// refusal here is indistinguishable, to them, from losing what they wrote.
		claim = await awaitSettlement(store, key, claim);
	}
	if (claim.status === 'replay') {
		log('info', 'contribute.submit_replayed', { collection_id: session.collectionId });
		return { result: claim.result, replayed: true };
	}
	if (claim.status === 'in_flight') {
		// Still running after the wait. The claim belongs to the other attempt, so
		// it is not abandoned here; the client retries and gets the replay.
		//
		// `retryAfter` is what the store says is left on that attempt's lease, not
		// a constant. That matters because the other attempt may not be running at
		// all — an RPC that timed out leaves a claim behind — and the lease is the
		// point at which this op id becomes writable again. Telling the client to
		// come back sooner than that just spends its retries on more 429s.
		throw new ApiError('too_many_requests', claim.retryAfter);
	}

	try {
		const opened: OpenedDescriptor[] = request.media
			? [await openMediaDescriptor(config, request.media, session.collectionId)]
			: [];
		const media = opened.map((descriptor) => descriptor.args);
		if (media.length > MAX_MEDIA_PER_ITEM) throw new ApiError('rejected');

		/*
		 * The body stays STRUCTURED all the way down. Two parameters, never one
		 * flattened string — PROMPTS.md §2's two-field scaffold is structural in
		 * the database, and this is the last place it could have been undone.
		 *
		 * Validated against the generated signature: `SubmitRpcArgs` is asserted
		 * mutually assignable with `Database['public']['Functions']
		 * ['submit_contribution']['Args']` in schemas.ts, so a renamed parameter
		 * fails `svelte-check` here rather than 404ing in production.
		 */
		const args = SubmitRpcArgs.parse({
			p_secret: session.linkSecret,
			p_prompt_id: request.prompt_id,
			p_what_happened: request.body.what_happened,
			p_why_it_mattered: request.body.why_it_mattered,
			p_author_display_name: request.author_display_name,
			...(request.author_timezone ? { p_author_timezone: request.author_timezone } : {}),
			...(request.body_lang ? { p_body_lang: request.body_lang } : {}),
			...(request.event_date ? { p_event_date: request.event_date } : {}),
			...(request.event_date_precision
				? { p_event_date_precision: request.event_date_precision }
				: {}),
			...(media.length > 0 ? { p_media: media } : {})
		});

		const raw = await rpc(config, 'submit_contribution', args);
		const parsed = SubmitResult.safeParse(raw);
		if (!parsed.success) {
			log('error', 'contribute.submit_unparseable', { collection_id: session.collectionId });
			throw new ApiError('server_error');
		}

		await store.complete(key, parsed.data);

		// The words are written and the receipt is recorded. Now, and only now,
		// the photo is committed with the hash the server computed — and nothing
		// about that step can un-succeed the write (`commitAfterSubmit` never
		// throws).
		for (const descriptor of opened) {
			await commitAfterSubmit(committer, {
				r2Key: descriptor.args.r2_key,
				contentHashHex: descriptor.contentHashHex,
				byteSize: descriptor.args.byte_size
			});
		}

		log('info', 'contribute.submitted', {
			collection_id: session.collectionId,
			// The anchor is the measurement PROMPTS.md §7 exists for, and it is not
			// content: it is which of six labelled buttons was pressed.
			prompt_id: request.prompt_id,
			has_media: media.length > 0
		});

		return { result: parsed.data, replayed: false };
	} catch (thrown) {
		/*
		 * Release the claim immediately for failures that happened BEFORE the row
		 * could have been written — a rejected descriptor, a refused link. The
		 * contributor retries and it goes straight through.
		 *
		 * A `server_error` is the ambiguous one: the RPC may have committed and
		 * lost its response, or may never have run. So its claim is not released
		 * here, and a retry inside the lease replays nothing and writes nothing.
		 *
		 * But the claim is only a LEASE now (idempotency.ts), not the ten-minute
		 * result TTL. That is deliberate, and it is the trade this product's
		 * priorities decide: hold it for ten minutes and the far more likely case
		 * — Postgres unreachable, nothing written — becomes a message lost behind
		 * ten minutes of 429s, with the contributor told to retry in two seconds
		 * the whole time. Expire it in seconds and the narrow "committed, then the
		 * connection died" case can produce a duplicate. A duplicate is visible
		 * and removable; a message that was never written is neither.
		 *
		 * The version of this with no trade in it needs `submit_contribution` to
		 * take the op id itself and dedupe under the same transaction as the
		 * insert. That is a migration this milestone does not own.
		 */
		if (thrown instanceof ApiError && thrown.code !== 'server_error') {
			await store.abandon(key);
		}
		throw thrown;
	}
}

/**
 * Poll briefly for a concurrent attempt on the same op id to settle. Bounded at
 * a second and a half, so no request ever hangs on this.
 *
 * Three outcomes, and the caller must handle all three:
 *   `replay`     the other attempt succeeded — return its result and receipt.
 *   `fresh`      the other attempt failed and released the claim, which this
 *                call has now taken. Proceed with the write.
 *   `in_flight`  still running. The claim is not ours to abandon.
 */
async function awaitSettlement(
	store: IdempotencyStore,
	key: string,
	initial: IdempotencyLookup
): Promise<IdempotencyLookup> {
	// Seeded with the claim we already have, so that falling out of the loop
	// still reports a real remaining lease rather than a made-up number.
	let lookup: IdempotencyLookup = initial;
	for (let attempt = 0; attempt < 6; attempt += 1) {
		await new Promise((resolve) => setTimeout(resolve, 250));
		lookup = await store.begin(key);
		if (lookup.status !== 'in_flight') return lookup;
	}
	return lookup;
}
