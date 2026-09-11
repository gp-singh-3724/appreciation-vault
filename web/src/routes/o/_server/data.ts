/**
 * The organizer's data layer. Domain shapes in, domain shapes out; every call
 * runs as the signed-in organizer, so RLS decides what is legal.
 *
 * Read FEATURES.md §3 alongside this file. Two things it encodes that are
 * easy to lose:
 *
 * 1. REVEAL INTENT IS A TRIPLE, NOT AN INSTANT. `(reveal_local_date,
 *    reveal_local_time, reveal_timezone)` in the RECIPIENT's timezone is what
 *    the organizer sets; `reveal_at` is derived by the database and recomputed
 *    nightly. Nothing in this file ever sends a bare instant for a reveal, and
 *    nothing here ever computes one — a frozen instant fires on the wrong local
 *    day when tzdata changes, and a birthday that lands a day late is
 *    unrecoverable (FEATURES.md §3.1, TECH.md §7.1).
 *
 * 2. MODERATION IS PER ITEM, BY THE ORGANIZER, AND ONLY BEFORE REVEAL.
 *    FEATURES.md §4.6 makes reviewing every message a v1 non-negotiable,
 *    because "write anything to this person" is exactly how cruelty arrives.
 *    `moderation_state` is the organizer's column and nothing else is; the
 *    owner holds `visibility` and the clock holds `revealed_at`.
 * */
import { insert, rpc, select, update, RestError, type RestContext } from './rest';

export type { RestContext };
export { RestError };

/* ------------------------------------------------------------------------ */
/* Shapes                                                                     */
/* ------------------------------------------------------------------------ */

export type CollectionState =
	| 'draft'
	| 'collecting'
	| 'moderating'
	| 'scheduled'
	| 'revealed'
	| 'cancelled';

export type ModerationState = 'pending' | 'approved' | 'rejected' | 'auto_held';

export interface Collection {
	readonly id: string;
	readonly occasion: string;
	readonly state: CollectionState;
	readonly surprise: boolean;
	readonly recipientName: string;
	readonly recipientTimezone: string;
	/** The intent, exactly as the organizer set it. */
	readonly revealLocalDate: string;
	readonly revealLocalTime: string;
	readonly revealTimezone: string;
	/** Derived by the database. Read-only here, and only ever used to compare against now. */
	readonly revealAt: string;
	readonly deadlineAt: string | null;
	readonly createdAt: string;
	/**
	 * The recipient's person and vault ids. Not secrets — they are what the
	 * recipient's reveal / web-vault capability is bound to (`$lib/server/reveal/
	 * token.ts`), and the database re-checks both on every open.
	 */
	readonly recipientPersonId: string;
	readonly recipientVaultId: string;
}

export interface ContributedMessage {
	readonly id: string;
	/**
	 * Null when the database will not disclose the contributor's name to the
	 * organizer. See the note on `listMessages` — this is a real gap today and
	 * the UI is written to survive it rather than to pretend.
	 */
	readonly authorName: string | null;
	readonly promptId: string;
	readonly createdAt: string;
	readonly whatHappened: string;
	readonly whyItMattered: string;
	readonly bodyLang: string;
	readonly moderationState: ModerationState;
	readonly revealed: boolean;
}

export interface ShareLink {
	readonly id: string;
	readonly createdAt: string;
	readonly expiresAt: string | null;
	readonly revokedAt: string | null;
}

/* ------------------------------------------------------------------------ */
/* Identity                                                                   */
/* ------------------------------------------------------------------------ */

interface PersonRow {
	id: string;
	display_name: string;
	timezone: string;
	locale: string;
}

interface VaultRow {
	id: string;
	owner_person_id: string;
}

/**
 * Every signed-in human owns a vault, whether or not anyone has ever written
 * for them — FEATURES.md §1.1's second front door depends on the vault existing
 * before it is filled, and DESIGN.md §8 makes the empty state the most
 * important screen in the product rather than an error.
 *
 * Runs once, on the auth callback. `auth_user_id` is not in the SELECT grant of
 * 0002, so there is no way to look a person up by it; instead the ids are
 * generated here (both are in the INSERT grant) and the vault row is the
 * authoritative way back to the person id afterwards, because
 * `vault_select_owner` returns exactly the caller's own.
 */
export async function bootstrapPerson(
	context: RestContext,
	authUserId: string,
	displayName: string,
	timezone: string,
	locale: string
): Promise<string> {
	const existing = await select<VaultRow>(
		context,
		'vault',
		'select=id,owner_person_id&limit=1',
		'vault.self'
	);
	if (existing.length > 0) return existing[0].owner_person_id;

	const personId = crypto.randomUUID();
	try {
		await insert(
			context,
			'person',
			{
				id: personId,
				auth_user_id: authUserId,
				display_name: displayName,
				timezone,
				locale
			},
			'person.insert_self'
		);
	} catch (error) {
		// 23505: the person row already exists but its vault does not — only
		// reachable if a previous bootstrap died between the two writes.
		if (!(error instanceof RestError) || error.status !== 409) throw error;
		const mine = await select<PersonRow>(
			context,
			'person',
			'select=id,display_name,timezone,locale&limit=2',
			'person.self'
		);
		if (mine.length !== 1) throw error;
		await ensureVault(context, mine[0].id);
		return mine[0].id;
	}

	await ensureVault(context, personId);
	return personId;
}

async function ensureVault(context: RestContext, personId: string): Promise<void> {
	await insert(
		context,
		'vault',
		{ id: crypto.randomUUID(), owner_person_id: personId },
		'vault.insert_self'
	);
}

/** Fallback when the person-id cookie is missing: the caller's own vault names them. */
export async function resolvePersonId(context: RestContext): Promise<string | null> {
	const rows = await select<VaultRow>(
		context,
		'vault',
		'select=id,owner_person_id&limit=1',
		'vault.self'
	);
	return rows.length > 0 ? rows[0].owner_person_id : null;
}

export async function readPerson(
	context: RestContext,
	personId: string
): Promise<PersonRow | null> {
	const rows = await select<PersonRow>(
		context,
		'person',
		`select=id,display_name,timezone,locale&id=eq.${personId}&limit=1`,
		'person.read'
	);
	return rows[0] ?? null;
}

/* ------------------------------------------------------------------------ */
/* Collections                                                                */
/* ------------------------------------------------------------------------ */

interface CollectionRow {
	id: string;
	occasion: string;
	state: CollectionState;
	surprise: boolean;
	reveal_local_date: string;
	reveal_local_time: string;
	reveal_timezone: string;
	reveal_at: string;
	deadline_at: string | null;
	created_at: string;
	recipient_person_id: string;
	recipient_vault_id: string;
	recipient: { display_name: string; timezone: string } | null;
}

/*
 * Two foreign keys run from `collection` to `person`, so the embed has to name
 * the constraint. These are the names Postgres generates for the column
 * definitions in 0001; if a migration ever renames them, PostgREST answers 400
 * rather than silently returning the wrong person.
 */
const COLLECTION_COLUMNS =
	'id,occasion,state,surprise,' +
	'reveal_local_date,reveal_local_time,reveal_timezone,reveal_at,deadline_at,created_at,' +
	'recipient_person_id,recipient_vault_id,' +
	'recipient:person!collection_recipient_person_id_fkey(display_name,timezone)';

function toCollection(row: CollectionRow): Collection {
	return {
		id: row.id,
		occasion: row.occasion,
		state: row.state,
		surprise: row.surprise,
		recipientName: row.recipient?.display_name ?? '',
		recipientTimezone: row.recipient?.timezone ?? row.reveal_timezone,
		revealLocalDate: row.reveal_local_date,
		// Postgres renders `time` as HH:MM:SS; the form only ever deals in HH:MM.
		revealLocalTime: row.reveal_local_time.slice(0, 5),
		revealTimezone: row.reveal_timezone,
		revealAt: row.reveal_at,
		deadlineAt: row.deadline_at,
		createdAt: row.created_at,
		recipientPersonId: row.recipient_person_id,
		recipientVaultId: row.recipient_vault_id
	};
}

/**
 * The organizer's own collections. Not a feed (DESIGN.md §13): it is a list of
 * things this person started, ordered by the date each one matters on, with no
 * activity, no counts and no badges.
 */
export async function listCollections(
	context: RestContext,
	organizerPersonId: string
): Promise<Collection[]> {
	const rows = await select<CollectionRow>(
		context,
		'collection',
		`select=${encodeURIComponent(COLLECTION_COLUMNS)}` +
			`&organizer_person_id=eq.${organizerPersonId}` +
			`&state=neq.cancelled` +
			`&order=reveal_local_date.asc`,
		'collection.list'
	);
	return rows.map(toCollection);
}

export async function getCollection(
	context: RestContext,
	collectionId: string
): Promise<Collection | null> {
	const rows = await select<CollectionRow>(
		context,
		'collection',
		`select=${encodeURIComponent(COLLECTION_COLUMNS)}&id=eq.${collectionId}&limit=1`,
		'collection.get'
	);
	return rows[0] ? toCollection(rows[0]) : null;
}

export interface NewCollection {
	readonly recipientName: string;
	/** IANA name. The reveal fires in THIS zone, not the organizer's. */
	readonly recipientTimezone: string;
	readonly recipientLocale: string;
	readonly occasion: string;
	readonly revealLocalDate: string;
	readonly revealLocalTime: string;
	/** A local date in the recipient's zone; the database turns it into an instant. */
	readonly deadlineLocalDate: string | null;
	readonly surprise: boolean;
}

/**
 * Creating a collection is four writes — the recipient's person row, their
 * vault, the collection, and its opening state — and it CANNOT be done from a
 * client under the RLS of 0002, by design:
 *
 *   - `person_insert_self` allows only `auth_user_id = auth.uid()`, and a
 *     recipient has no account at all (FEATURES.md §3: "may exist with no
 *     account").
 *   - `vault_insert_owner` allows only `owner_person_id = current_person_id()`.
 *
 * That is the correct posture — an authenticated user must not be able to mint
 * arbitrary people and vaults — so the write belongs in a SECURITY DEFINER RPC
 * next to the other organizer RPCs in 0003. It is also the only way to get the
 * four writes into ONE transaction; done from here, a failure halfway leaves an
 * orphan person and an empty vault behind for ever.
 *
 * REQUIRED MIGRATION (owned by the database area, not by this one). Reproduced
 * in full so it can be lifted verbatim:
 *
 *   create function public.create_collection(
 *     p_recipient_name      text,
 *     p_recipient_timezone  text,
 *     p_recipient_locale    text,
 *     p_occasion            text,
 *     p_reveal_local_date   date,
 *     p_reveal_local_time   time,
 *     p_deadline_local_date date,
 *     p_surprise            boolean)
 *   returns uuid
 *   language plpgsql volatile security definer set search_path = ''
 *   as $$
 *   declare
 *     v_organizer uuid := app.current_person_id();
 *     v_recipient uuid;
 *     v_vault     uuid;
 *     v_id        uuid;
 *   begin
 *     if v_organizer is null then
 *       raise exception 'no person row for the caller' using errcode = '42501';
 *     end if;
 *     -- A recipient exists with no account and never authenticates here.
 *     insert into public.person (display_name, timezone, locale)
 *     values (p_recipient_name, p_recipient_timezone, p_recipient_locale)
 *     returning id into v_recipient;
 *     insert into public.vault (owner_person_id) values (v_recipient)
 *     returning id into v_vault;
 *     insert into public.collection (
 *       organizer_person_id, recipient_person_id, recipient_vault_id,
 *       occasion, deadline_at, reveal_local_date, reveal_local_time,
 *       reveal_timezone, surprise)
 *     values (
 *       v_organizer, v_recipient, v_vault,
 *       p_occasion,
 *       case when p_deadline_local_date is null then null
 *            else ((p_deadline_local_date + 1)::timestamp
 *                    at time zone p_recipient_timezone) - interval '1 microsecond' end,
 *       p_reveal_local_date, p_reveal_local_time, p_recipient_timezone, p_surprise)
 *     returning id into v_id;
 *     -- The link is minted on the next screen; the collection opens ready for it.
 *     update public.collection set state = 'collecting' where id = v_id;
 *     return v_id;
 *   end;
 *   $$;
 *
 *   grant execute on function public.create_collection(
 *     text, text, text, text, date, time, date, boolean) to authenticated;
 *
 * The deadline is computed in SQL from a LOCAL DATE in the recipient's zone for
 * the same reason the reveal is: sending an instant from a browser bakes in
 * whatever that browser believed the offset was, which is not the recipient's
 * zone and is not necessarily right on the day.
 */
export async function createCollection(
	context: RestContext,
	input: NewCollection
): Promise<string> {
	return await rpc<string>(
		context,
		'create_collection',
		{
			p_recipient_name: input.recipientName,
			p_recipient_timezone: input.recipientTimezone,
			p_recipient_locale: input.recipientLocale,
			p_occasion: input.occasion,
			p_reveal_local_date: input.revealLocalDate,
			p_reveal_local_time: input.revealLocalTime,
			p_deadline_local_date: input.deadlineLocalDate,
			p_surprise: input.surprise
		},
		'collection.create'
	);
}

/** Only the reveal intent, the deadline and surprise are organizer-writable (0002 GRANTs). */
export async function updateRevealIntent(
	context: RestContext,
	collectionId: string,
	patch: { revealLocalDate: string; revealLocalTime: string; revealTimezone: string }
): Promise<void> {
	await update(
		context,
		'collection',
		`id=eq.${collectionId}`,
		{
			reveal_local_date: patch.revealLocalDate,
			reveal_local_time: patch.revealLocalTime,
			reveal_timezone: patch.revealTimezone
		},
		'collection.update_intent'
	);
}

export async function setCollectionState(
	context: RestContext,
	collectionId: string,
	state: Exclude<CollectionState, 'scheduled' | 'revealed'>
): Promise<void> {
	await rpc<CollectionState>(
		context,
		'set_collection_state',
		{ p_collection_id: collectionId, p_state: state },
		'collection.set_state'
	);
}

/* ------------------------------------------------------------------------ */
/* The share link                                                             */
/* ------------------------------------------------------------------------ */

interface LinkRow {
	id: string;
	created_at: string;
	expires_at: string | null;
	revoked_at: string | null;
}

/**
 * TECH.md §6 — the link carries an OPAQUE SECRET, never a JWT, and only its
 * sha256 is stored. So the secret is returned exactly once, at mint time, and
 * can never be shown again: `listLinks` can tell the organizer that a link
 * exists and whether it still works, and nothing more. A lost link is
 * re-minted, not recovered.
 */
export async function listLinks(
	context: RestContext,
	collectionId: string
): Promise<ShareLink[]> {
	const rows = await select<LinkRow>(
		context,
		'collection_link',
		`select=id,created_at,expires_at,revoked_at&collection_id=eq.${collectionId}` +
			`&order=created_at.desc`,
		'link.list'
	);
	return rows.map((row) => ({
		id: row.id,
		createdAt: row.created_at,
		expiresAt: row.expires_at,
		revokedAt: row.revoked_at
	}));
}

export interface MintedLink {
	readonly linkId: string;
	/** Shown once. Never persisted anywhere on this side either — not in a cookie, not in a log. */
	readonly secret: string;
}

export async function mintLink(
	context: RestContext,
	collectionId: string
): Promise<MintedLink> {
	const rows = await rpc<Array<{ link_id: string; secret: string }>>(
		context,
		'create_collection_link',
		{ p_collection_id: collectionId, p_expires_at: null, p_max_submissions: 200 },
		'link.create'
	);
	const row = rows[0];
	if (!row) throw new RestError(500, null, 'link.create');
	return { linkId: row.link_id, secret: row.secret };
}

export async function revokeLink(context: RestContext, linkId: string): Promise<void> {
	await rpc<void>(context, 'revoke_collection_link', { p_link_id: linkId }, 'link.revoke');
}

/* ------------------------------------------------------------------------ */
/* The recipient's link, and the claim                                       */
/* ------------------------------------------------------------------------ */

/**
 * The reveal link — what the RECIPIENT opens at `/r/<secret>` — is a
 * `recipient_link` row since 0010: hash-stored like the share link, shown
 * once, revocable one at a time. The same row is the recipient's claim
 * authority for binding the vault to an account, which is why it is a row and
 * not a signed token: a claim must be refusable per link, not per signing key.
 *
 * `kind` is `reveal` here always. Handover codes are the other kind of the
 * same row, minted from /o/account/handover, and they never open the reveal.
 */
export interface RecipientLink {
	readonly id: string;
	readonly createdAt: string;
	readonly expiresAt: string | null;
	readonly revokedAt: string | null;
	/** Set when THIS link was the one presented at the claim. */
	readonly claimedAt: string | null;
}

interface RecipientLinkRow {
	id: string;
	created_at: string;
	expires_at: string | null;
	revoked_at: string | null;
	claimed_at: string | null;
}

/** Metadata only: the hash, person and vault ids are withheld from the grant (0010 §2). */
export async function listRecipientLinks(
	context: RestContext,
	collectionId: string
): Promise<RecipientLink[]> {
	const rows = await select<RecipientLinkRow>(
		context,
		'recipient_link',
		`select=id,created_at,expires_at,revoked_at,claimed_at` +
			`&collection_id=eq.${collectionId}&kind=eq.reveal&order=created_at.desc`,
		'recipient_link.list'
	);
	return rows.map((row) => ({
		id: row.id,
		createdAt: row.created_at,
		expiresAt: row.expires_at,
		revokedAt: row.revoked_at,
		claimedAt: row.claimed_at
	}));
}

/** Returns the secret exactly once (0010 §5). Never persisted here, never logged. */
export async function mintRecipientLink(
	context: RestContext,
	collectionId: string
): Promise<MintedLink> {
	const rows = await rpc<Array<{ link_id: string; secret: string }>>(
		context,
		'create_recipient_link',
		{ p_collection_id: collectionId, p_expires_at: null },
		'recipient_link.create'
	);
	const row = rows[0];
	if (!row) throw new RestError(500, null, 'recipient_link.create');
	return { linkId: row.link_id, secret: row.secret };
}

/**
 * Same semantics as `revokeLink`: idempotent, organizer only. After this the
 * link neither opens the reveal nor claims. It is the organizer's answer to a
 * link that went to the wrong person BEFORE the recipient claimed — the one
 * window the trust model in 0010's header cannot close by itself.
 */
export async function revokeRecipientLink(context: RestContext, linkId: string): Promise<void> {
	await rpc<void>(
		context,
		'revoke_recipient_link',
		{ p_link_id: linkId },
		'recipient_link.revoke'
	);
}

/**
 * Whether the recipient has bound an account, and to which mailbox.
 *
 * This is the visible half of 0010's mitigation for a reveal link that leaks
 * before the first claim: the organizer — the one person who knows who the
 * recipient is — sees "claimed by <email>" and can tell a wrong claim from a
 * right one. The address is read from GoTrue at call time and shown on a
 * no-store page; it is never copied into a row and never logged (`$lib/log`
 * refuses a field called `email`).
 */
export interface ClaimStatus {
	readonly claimed: boolean;
	readonly claimedAt: string | null;
	readonly claimedVia: 'reveal' | 'handover' | 'recovery_code' | null;
	readonly claimedByEmail: string | null;
}

export async function readClaimStatus(
	context: RestContext,
	collectionId: string
): Promise<ClaimStatus> {
	const raw = await rpc<{
		ok?: boolean;
		claimed?: boolean;
		claimed_at?: string | null;
		claimed_via?: string | null;
		claimed_by_email?: string | null;
	} | null>(
		context,
		'collection_claim_status',
		{ p_collection_id: collectionId },
		'collection.claim_status'
	);

	const via = raw?.claimed_via;
	return {
		claimed: raw?.claimed === true,
		claimedAt: raw?.claimed_at ?? null,
		claimedVia:
			via === 'reveal' || via === 'handover' || via === 'recovery_code' ? via : null,
		claimedByEmail: raw?.claimed_by_email ?? null
	};
}

/* ------------------------------------------------------------------------ */
/* Messages and moderation                                                    */
/* ------------------------------------------------------------------------ */

interface ItemRow {
	id: string;
	prompt_id: string;
	created_at: string;
	moderation_state: ModerationState;
	revealed_at: string | null;
	body: { what_happened?: string; why_it_mattered?: string } | null;
	body_lang: string;
	author: { display_name: string } | null;
}

/*
 * KNOWN GAP, and it is a database one rather than a UI one.
 *
 * `app.person_visible` (0002) lets the caller see a person if it is themselves,
 * if that person contributes to a vault the CALLER OWNS, or if that person is a
 * party to a collection the caller organizes. A contributor to a collection the
 * caller organizes is none of those three: the vault belongs to the recipient,
 * not to the organizer. So the embed below resolves to null today and the
 * organizer moderates unattributed messages — which is workable but poor, since
 * knowing who wrote something is most of how a human judges it.
 *
 * The fix is one more branch on that function, and it belongs to the database
 * area:
 *
 *   or exists (select 1
 *                from public.item i
 *                join public.collection c on c.id = i.collection_id
 *                join public.person o     on o.id = c.organizer_person_id
 *               where i.author_person_id = p_person_id
 *                 and o.auth_user_id = (select auth.uid()))
 *
 * Nothing on this side changes when it lands. Until then `authorName` is null
 * and every surface that shows a contributor is written to say so plainly
 * rather than to invent a name.
 */
const ITEM_COLUMNS =
	'id,prompt_id,created_at,moderation_state,revealed_at,body,body_lang,' +
	'author:person!item_author_person_id_fkey(display_name)';

/**
 * Every message in the collection, oldest first — the order they were written
 * in, which is the only order that is not a ranking.
 *
 * `withBodies` is false once the collection has revealed. FEATURES.md §4.6
 * gives the organizer review BEFORE the reveal; afterwards the messages are the
 * recipient's, and the organizer's job is done. The bodies are then not
 * requested at all, so they never cross the network — hiding them in the
 * template would leave them sitting in the SSR payload.
 */
export async function listMessages(
	context: RestContext,
	collectionId: string,
	withBodies: boolean
): Promise<ContributedMessage[]> {
	const columns = withBodies
		? ITEM_COLUMNS
		: ITEM_COLUMNS.replace('body,body_lang,', 'body_lang,');
	const rows = await select<ItemRow>(
		context,
		'item',
		`select=${encodeURIComponent(columns)}&collection_id=eq.${collectionId}` +
			`&order=created_at.asc`,
		'item.list'
	);
	return rows.map((row) => ({
		id: row.id,
		authorName: row.author?.display_name ?? null,
		promptId: row.prompt_id,
		createdAt: row.created_at,
		whatHappened: row.body?.what_happened ?? '',
		whyItMattered: row.body?.why_it_mattered ?? '',
		bodyLang: row.body_lang,
		moderationState: row.moderation_state,
		revealed: row.revealed_at !== null
	}));
}

/**
 * FEATURES.md §4.6. `moderate_item` is a guarded transition, so replaying it is
 * a no-op that succeeds — a double-tapped Approve is harmless, and so is a
 * resubmitted form.
 */
export async function moderateItem(
	context: RestContext,
	itemId: string,
	state: 'approved' | 'rejected' | 'pending'
): Promise<void> {
	await rpc<unknown>(
		context,
		'moderate_item',
		{ p_item_id: itemId, p_state: state },
		'item.moderate'
	);
}

/* ------------------------------------------------------------------------ */
/* Scheduling the reveal                                                      */
/* ------------------------------------------------------------------------ */

export interface ScheduleResult {
	readonly runAt: string | null;
	readonly alreadyRevealed: boolean;
}

/**
 * Books the reveal. Once scheduled, `app.execute_reveal()` fires it
 * unconditionally on the day (TECH.md §7.1); the only refusals are a moment
 * already gone by or a collection that was cancelled.
 */
export async function scheduleReveal(
	context: RestContext,
	collectionId: string
): Promise<ScheduleResult> {
	const result = await rpc<{ run_at?: string; already_revealed?: boolean }>(
		context,
		'schedule_reveal',
		{ p_collection_id: collectionId },
		'collection.schedule'
	);
	return {
		runAt: result?.run_at ?? null,
		alreadyRevealed: result?.already_revealed === true
	};
}
