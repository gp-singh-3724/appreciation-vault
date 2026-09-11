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
	 * The contributor's own name, since 0011 §1. Still null when the database
	 * will not disclose it — see the note above `ITEM_COLUMNS`; the UI is written
	 * to survive that rather than to invent a name.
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

/**
 * Whether this person is the ORGANIZER of this collection, asked of the
 * database rather than inferred from a row coming back.
 *
 * Two policies select from `collection` (0002): `collection_select_organizer`,
 * and `collection_select_recipient` for a recipient whose collection has
 * revealed or was never a surprise. Anything that is the organizer's alone has
 * to say which one it means — `getCollection` returning a row does not.
 * `organizer_person_id` is in the SELECT grant, so this is one filtered read
 * and the filter is the answer.
 */
export async function organizes(
	context: RestContext,
	collectionId: string,
	personId: string
): Promise<boolean> {
	const rows = await select<{ id: string }>(
		context,
		'collection',
		`select=id&id=eq.${collectionId}&organizer_person_id=eq.${personId}&limit=1`,
		'collection.organizes'
	);
	return rows.length > 0;
}

/* ------------------------------------------------------------------------ */
/* DOOR A — the people this organizer has already collected for               */
/* ------------------------------------------------------------------------ */

/**
 * One person the SIGNED-IN organizer has collected for before.
 *
 * ── WHY THIS IS A LIST AND NOT A LOOKUP ────────────────────────────────────
 *
 * `0008 §4` deliberately closed the door that let a collection be created
 * against an existing vault id, and this must not reopen it. So the shape of
 * this feature is the shape of its security argument:
 *
 *   * there is NO parameter. Not a name, not an id, not a page, not a prefix.
 *     `my_past_recipients()` takes nothing and answers only about
 *     `collection.organizer_person_id = app.current_person_id()`.
 *   * the organizer therefore learns exactly what they already knew — who they
 *     have collected for — and a request they could forge tells them nothing
 *     they could not already read off their own /o home list.
 *   * there is no search, no autocomplete and no "enter a vault id" field
 *     anywhere in the UI, and `create_collection` re-verifies the scope itself
 *     rather than trusting the id that comes back up from the form.
 *
 * The `vaultId` is here because the collection lands in it; it is the same id
 * the organizer's own collection page already carries for a recipient they
 * created (`Collection.recipientVaultId`), so it is not a new disclosure.
 */
export interface PastRecipient {
	readonly personId: string;
	readonly displayName: string;
	/** Their zone as it was last set. Offered as the default, never forced. */
	readonly timezone: string;
	readonly locale: string;
	readonly vaultId: string;
	/** The day of the last collection for them, for "last year's birthday". */
	readonly lastRevealLocalDate: string | null;
}

interface PastRecipientRow {
	person_id?: string;
	display_name?: string;
	timezone?: string;
	locale?: string;
	vault_id?: string;
	last_reveal_local_date?: string | null;
}

/**
 * The organizer's own past recipients, newest first.
 *
 * An empty array is the honest answer to three different things, and all three
 * must render identically — the option simply does not appear:
 *
 *   * a first-time organizer, who has none;
 *   * a deployment whose schema predates the migration (PGRST202), so the
 *     one-collection-per-person world is still the only one that exists;
 *   * the database refusing for any other reason, which must never take the
 *     "start a collection" screen down with it. Door A is an offer, not a
 *     dependency, and /o/new works without it exactly as it always has.
 */
export async function listPastRecipients(context: RestContext): Promise<PastRecipient[]> {
	let rows: PastRecipientRow[];
	try {
		rows = await rpc<PastRecipientRow[] | null>(
			context,
			'my_past_recipients',
			{},
			'collection.past_recipients'
		).then((value) => value ?? []);
	} catch (error) {
		if (error instanceof RestError) return [];
		throw error;
	}
	return rows
		.filter(
			(row): row is Required<Pick<PastRecipientRow, 'person_id' | 'display_name' | 'vault_id'>> &
				PastRecipientRow =>
				typeof row.person_id === 'string' &&
				typeof row.display_name === 'string' &&
				typeof row.vault_id === 'string'
		)
		.map((row) => ({
			personId: row.person_id,
			displayName: row.display_name,
			timezone: typeof row.timezone === 'string' ? row.timezone : 'UTC',
			locale: typeof row.locale === 'string' ? row.locale : 'en',
			vaultId: row.vault_id,
			lastRevealLocalDate: row.last_reveal_local_date ?? null
		}));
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
	/**
	 * DOOR A. When set, this collection lands in the vault that person ALREADY
	 * has instead of minting a fresh person and a fresh vault — the year-two
	 * birthday `STRATEGY.md` §3 calls the whole wedge. Null is the original
	 * behaviour, unchanged.
	 *
	 * Only ever a `personId` this organizer's own `listPastRecipients()` just
	 * returned. The caller checks that before sending it, and
	 * `create_collection` checks it again against `organizer_person_id`; neither
	 * check is the other's excuse.
	 */
	readonly recipientPersonId: string | null;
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
 *
 * ── SINCE DOOR A: a ninth, DEFAULTED argument ──────────────────────────────
 *
 * `p_recipient_person_id uuid default null`. Null is the function quoted above,
 * unchanged. Non-null is the year-two birthday: the function must re-verify
 * that a collection exists with `organizer_person_id = app.current_person_id()`
 * AND `recipient_person_id = p_recipient_person_id` — raising 42501 otherwise —
 * and then reuse that person's EXISTING vault, inserting no person and no vault.
 * `p_recipient_name` is ignored in that branch: renaming a third party's person
 * row from a form field is not something an organizer may do by accident.
 *
 * That check is the entire security argument for Door A, and it lives in SQL
 * because SQL is the only tier a POST cannot go around.
 */
export async function createCollection(
	context: RestContext,
	input: NewCollection
): Promise<string> {
	const args: Record<string, unknown> = {
		p_recipient_name: input.recipientName,
		p_recipient_timezone: input.recipientTimezone,
		p_recipient_locale: input.recipientLocale,
		p_occasion: input.occasion,
		p_reveal_local_date: input.revealLocalDate,
		p_reveal_local_time: input.revealLocalTime,
		p_deadline_local_date: input.deadlineLocalDate,
		p_surprise: input.surprise
	};
	/*
	 * DOOR A, SENT ONLY WHEN IT IS USED.
	 *
	 * PostgREST resolves an RPC by the SET of argument names it is given, so
	 * naming `p_recipient_person_id` unconditionally would turn every ordinary
	 * collection into a PGRST202 on any deployment whose schema predates the
	 * migration. Omitting it keeps the original eight-argument signature the
	 * one that matches, which is what makes this file deployable ahead of the
	 * migration and behind it.
	 *
	 * It can only ever be non-null when `listPastRecipients()` returned rows,
	 * which itself requires the migration — so the two halves cannot get out of
	 * step in the direction that breaks.
	 */
	if (input.recipientPersonId !== null) {
		args.p_recipient_person_id = input.recipientPersonId;
	}
	return await rpc<string>(context, 'create_collection', args, 'collection.create');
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
 * ATTRIBUTION. Closed by 0011 §1, which is where the reasoning lives.
 *
 * `app.person_visible` (0002) let the caller see a person if it was themselves,
 * if that person contributed to a vault the CALLER OWNS, or if that person was a
 * party to a collection the caller organizes. A contributor to a collection the
 * caller organizes was none of those three — the vault belongs to the recipient,
 * not to the organizer — so the embed below resolved to null on every card and
 * the organizer performed the whole of the v1 safety check (FEATURES.md §4.6)
 * without the one fact a human uses to judge a message. 0011 §1 adds the missing
 * branch, scoped to items of a collection the caller organizes that have not
 * revealed, so a name is visible on exactly the cards the organizer can still
 * read and still decide (the same line 0008 §3 drew for the bodies).
 *
 * `authorName` is STILL nullable and every surface still survives it: a
 * deployment that has not applied 0011 answers null here, and so does an item
 * whose author row has gone. Saying "their name is not shown to you" is honest;
 * inventing "Anonymous" would be a claim about the message.
 *
 * Two things that do NOT follow from names being visible:
 *
 *  - Names are NOT unique and NOT de-duplicable by person id.
 *    `submit_contribution` mints a fresh person row per submission on purpose
 *    (0008 §2 — the alternative is an impersonation primitive on an
 *    unauthenticated path). Anything that lists writers goes through
 *    `_server/attribution.ts`, which says each name once.
 *  - Nothing here becomes a count. The names are names (DESIGN.md §13).
 */
const ITEM_COLUMNS =
	'id,prompt_id,created_at,moderation_state,revealed_at,body,body_lang,' +
	'author:person!item_author_person_id_fkey(display_name)';

/**
 * Every message in the collection, oldest first — the order they were written
 * in, which is the only order that is not a ranking.
 *
 * WHAT COMES BACK IS ALREADY NARROWED BY THE DATABASE, and that is where the
 * rule lives: `item_select_organizer` (0008 §3) is `collection_id is not null
 * and revealed_at is null and app.organizes_collection(collection_id)`. So a
 * message that has reached the recipient is not in this list at all, whatever
 * the collection's state says, and a message still pending after the birthday IS
 * — which is deliberate (TECH.md §7.1 rule 4) and is the whole of why the
 * organizer can still approve it.
 *
 * `withBodies` is therefore about the SCREEN, not about authority: a screen with
 * no reason to hold a stranger's message about their dead mother does not ask
 * for one, because asking would leave it sitting in the SSR payload. Only
 * /review asks.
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
