/**
 * Zod for every payload that crosses into this app, and the type-level welds
 * that tie those schemas to the generated database types.
 *
 * ── Why the welds exist ───────────────────────────────────────────────────
 *
 * A validator that agrees with the database *today* is worthless; the failure
 * mode is a migration renaming `r2_key` or adding a value to `date_precision`,
 * everything still compiling, and the first person to find out being a
 * contributor whose message vanishes on a birthday.
 *
 * So three things are bound to `database.types.ts` rather than restated:
 *
 *   1. Enum values are taken from the generated `Constants` at RUNTIME. Add a
 *      value to `date_precision` in a migration and the validator accepts it
 *      the moment types are regenerated — no second list to forget.
 *   2. The RPC argument object is asserted MUTUALLY ASSIGNABLE with the
 *      generated `Args` type, and its key set asserted identical. Rename a
 *      parameter in `0003_functions.sql` and `svelte-check` fails here.
 *   3. The media descriptor's field names are asserted to be a subset of
 *      `media_object`'s Insert keys, because those names travel inside
 *      `submit_contribution`'s `p_media` jsonb and the function reads them out
 *      by string key — the one place a rename could not otherwise be caught.
 *
 * ── What is NOT validated here, on purpose ────────────────────────────────
 *
 * There is no specificity check, no minimum word count, no adjective filter.
 * PROMPTS.md §4: the nudge is a client concern, it appears once, it is
 * dismissible, and it NEVER blocks. A server-side check would be a block.
 * *A generic message is worth more than no message.* The only content rule
 * below is the one the database already enforces — `what_happened` must not be
 * empty — and its purpose is to turn a guaranteed round-trip failure into a
 * fast one, not to judge what was written.
 *
 * There is also no AI anywhere in this file or anything it calls. FEATURES.md
 * §1.2 and STRATEGY.md §4: no drafting, no polishing, no suggestions.
 */

import { z } from 'zod';
import type { Database, Json } from '$lib/db/database.types';
import { Constants } from '$lib/db/database.types';

/* ── type-level assertion helpers ─────────────────────────────────────────── */

type Assert<T extends true> = T;
type Equal<A, B> =
	(<T>() => T extends A ? 1 : 2) extends <T>() => T extends B ? 1 : 2 ? true : false;
type MutuallyAssignable<A, B> = [A] extends [B] ? ([B] extends [A] ? true : false) : false;

/* ── primitives ───────────────────────────────────────────────────────────── */

/**
 * The opaque collection link secret.
 *
 * `app.mint_secret()` returns 64 lowercase hex characters (two UUIDs, 256 bits
 * from the same CSPRNG). The bounds are wider than that on purpose: a link
 * already pasted into a WhatsApp thread must keep resolving after the mint
 * format changes (TECH.md §7.2), so this validates *shape*, never *format*.
 * The database decides whether a secret is real, by hash lookup.
 */
export const LinkSecret = z
	.string()
	.min(32)
	.max(128)
	.regex(/^[A-Za-z0-9_-]+$/);

/** The receipt from a submission. Same class of value, same rules. */
export const ReceiptSecret = LinkSecret;

/**
 * A client-generated operation id, for idempotency.
 *
 * The contributor is on a phone, on a train, on a connection that drops between
 * the write committing and the response arriving. Without this, the retry their
 * thumb makes for them posts the message twice — and a duplicate in a vault is
 * not a duplicate row, it is the same memory told twice on a birthday.
 */
export const OpId = z
	.string()
	.min(16)
	.max(64)
	.regex(/^[A-Za-z0-9_-]+$/);

/** BCP-47-ish. `person.locale` and `item.body_lang` both take these. */
export const LanguageTag = z
	.string()
	.min(2)
	.max(16)
	.regex(/^[a-zA-Z]{2,3}(-[A-Za-z0-9]{2,8})*$/);

/**
 * An IANA zone id. `app.is_iana_timezone()` is the authority — it checks
 * `pg_timezone_names` — and falls back to the collection's reveal zone when the
 * value is not one. So this only has to reject shapes that could not possibly
 * be a zone.
 */
export const Timezone = z
	.string()
	.min(1)
	.max(64)
	.regex(/^[A-Za-z0-9+_-]+(\/[A-Za-z0-9+_.-]+)*$/);

/** `YYYY-MM-DD`. Postgres does the calendar validation. */
export const IsoDate = z.string().regex(/^\d{4}-\d{2}-\d{2}$/);

/**
 * Runtime-bound to the generated enum. Not a restated literal union.
 * `Constants` comes out of the same generator as `Database`, so this list is
 * whatever the migration says it is.
 */
export const DatePrecision = z.enum(Constants.public.Enums.date_precision);
type _DatePrecisionMatchesDatabase = Assert<
	Equal<z.infer<typeof DatePrecision>, Database['public']['Enums']['date_precision']>
>;

/**
 * The prompt id.
 *
 * Validated for shape only. The database is the authority on which anchors
 * exist and which are offered: `submit_contribution` raises `22023 unknown
 * anchor` unless the id names an ACTIVE row with `category = 'anchor'`, and it
 * does so BEFORE consuming a submission slot. Restating the list here would
 * create a second source of truth that goes stale silently — and worse, would
 * let a sentinel (`self.note`, `import.screenshot`) through if this file were
 * ever loosened, which would poison the per-anchor measurement PROMPTS.md §7
 * calls the highest-leverage thing the product can learn.
 */
export const PromptId = z
	.string()
	.min(1)
	.max(64)
	.regex(/^[a-z][a-z0-9_.]*$/);

/* ── the structured body ──────────────────────────────────────────────────── */

/**
 * Two fields. Fact first, significance second. PROMPTS.md §2: *"the structure
 * is fixed: two fields."*
 *
 * It is an object on the wire rather than two sibling strings so that flattening
 * it into one paragraph is not something a caller can do by accident. The
 * database mirrors this — `submit_contribution` takes two separate parameters
 * and builds the jsonb itself, so there is no route by which one
 * undifferentiated blob reaches `item.body`.
 *
 * `why_it_mattered` may be empty. The second field carries the meaning, but a
 * contributor who only manages the first has still written something true, and
 * the database defaults it to `''` rather than refusing.
 */
export const ContributionBody = z.object({
	what_happened: z.string().trim().min(1).max(4000),
	why_it_mattered: z.string().trim().max(4000).default('')
});

/* ── media ────────────────────────────────────────────────────────────────── */

/** 12 MB after client-side compression. Generous for a phone photo. */
export const MAX_MEDIA_BYTES = 12 * 1024 * 1024;

/**
 * v1 collections are text plus ONE photo (STRATEGY.md §3, decision 7), and
 * `submit_contribution` refuses more than one attachment outright.
 */
export const MAX_MEDIA_PER_ITEM = 1;

/** What R2 will accept a PUT for. Images only in v1; no voice, no video. */
export const AllowedMediaMime = z.enum(['image/jpeg', 'image/png', 'image/webp', 'image/avif']);

/**
 * The three fields `submit_contribution` reads out of each `p_media` element,
 * by string key, when it inserts into `media_object`.
 */
export const MediaArgs = z.object({
	r2_key: z.string().min(1).max(512),
	mime: AllowedMediaMime,
	byte_size: z.number().int().positive().max(MAX_MEDIA_BYTES)
});
export type MediaArgs = z.infer<typeof MediaArgs>;

/**
 * The weld. Rename `r2_key` or `byte_size` in `0001_schema.sql` and this stops
 * compiling — which is the only way to catch it, because the function reaches
 * those keys through `->>` and Postgres would happily hand back NULL for ever.
 */
type MediaObjectInsert = Database['public']['Tables']['media_object']['Insert'];
type _MediaArgsAreRealColumns = Assert<
	Equal<Exclude<keyof MediaArgs, keyof MediaObjectInsert>, never>
>;
type _MediaMimeIsAColumnType = Assert<
	[MediaArgs['mime']] extends [NonNullable<MediaObjectInsert['mime']>] ? true : false
>;

/* ── the RPC argument object ──────────────────────────────────────────────── */

type SubmitArgs = Database['public']['Functions']['submit_contribution']['Args'];

/**
 * A mirror of `submit_contribution`'s parameter list.
 *
 * This is NOT the inbound request schema — the client never names RPC
 * parameters. It exists so the object handed to PostgREST is checked against
 * the generated signature in two directions at compile time.
 *
 * `p_media` is typed as `Json` because that is what the generator emits for a
 * `jsonb` parameter; the runtime refinement re-validates it as an array of
 * `MediaArgs`, so the loose static type costs nothing.
 */
export const SubmitRpcArgs = z.object({
	p_secret: LinkSecret,
	p_prompt_id: PromptId,
	p_what_happened: z.string().min(1),
	p_why_it_mattered: z.string(),
	p_author_display_name: z.string(),
	p_author_timezone: Timezone.optional(),
	p_body_lang: LanguageTag.optional(),
	p_event_date: IsoDate.optional(),
	p_event_date_precision: DatePrecision.optional(),
	p_author_person_id: z.uuid().optional(),
	p_media: z
		.custom<Json>(
			(value) =>
				Array.isArray(value) &&
				value.length <= MAX_MEDIA_PER_ITEM &&
				value.every((entry) => MediaArgs.safeParse(entry).success)
		)
		.optional()
});

type _SubmitArgsKeysMatch = Assert<Equal<keyof z.infer<typeof SubmitRpcArgs>, keyof SubmitArgs>>;
type _SubmitArgsShapeMatches = Assert<MutuallyAssignable<z.infer<typeof SubmitRpcArgs>, SubmitArgs>>;

type PreviewArgs = Database['public']['Functions']['collection_preview']['Args'];
export const PreviewRpcArgs = z.object({ p_secret: LinkSecret });
type _PreviewArgsMatch = Assert<MutuallyAssignable<z.infer<typeof PreviewRpcArgs>, PreviewArgs>>;

type RevokeArgs = Database['public']['Functions']['revoke_by_receipt']['Args'];
export const RevokeRpcArgs = z.object({ p_receipt_secret: ReceiptSecret });
type _RevokeArgsMatch = Assert<MutuallyAssignable<z.infer<typeof RevokeRpcArgs>, RevokeArgs>>;

/* ── inbound request payloads ─────────────────────────────────────────────── */

/** POST /api/contribute/session */
export const SessionRequest = z.object({ secret: LinkSecret });
export type SessionRequest = z.infer<typeof SessionRequest>;

/**
 * POST /api/contribute/submit
 *
 * The link secret is NOT in here. By this point it lives sealed inside the
 * session token, which is the entire point of the exchange (TECH.md §6).
 */
export const SubmitRequest = z.object({
	op_id: OpId,
	prompt_id: PromptId,
	body: ContributionBody,
	/**
	 * Optional, and empty is fine. `submit_contribution` falls back to
	 * 'Someone'. Requiring a name here would be an authentication wall by
	 * another route, and contributors never authenticate (TECH.md §8).
	 */
	author_display_name: z.string().trim().max(120).default(''),
	author_timezone: Timezone.optional(),
	body_lang: LanguageTag.optional(),
	event_date: IsoDate.optional(),
	event_date_precision: DatePrecision.optional(),
	/** A media descriptor minted by /api/media/commit. Signed, so unforgeable. */
	media: z.string().min(1).max(2048).optional()
});
export type SubmitRequest = z.infer<typeof SubmitRequest>;

/** POST /api/contribute/receipt — the author revoking their own message. */
export const ReceiptRequest = z.object({ receipt_secret: ReceiptSecret });
export type ReceiptRequest = z.infer<typeof ReceiptRequest>;

/** POST /api/media/init */
export const MediaInitRequest = z.object({
	mime: AllowedMediaMime,
	/**
	 * Declared up front so a file too large is refused before a byte crosses the
	 * network. It is a claim, not a fact — /api/media/commit reads the real size
	 * back from R2 and refuses a mismatch.
	 */
	byte_size: z.number().int().positive().max(MAX_MEDIA_BYTES)
});
export type MediaInitRequest = z.infer<typeof MediaInitRequest>;

/** POST /api/media/commit */
export const MediaCommitRequest = z.object({ ticket: z.string().min(1).max(2048) });
export type MediaCommitRequest = z.infer<typeof MediaCommitRequest>;

/** POST /api/media/grant */
export const MediaGrantRequest = z.object({ media: z.string().min(1).max(2048) });
export type MediaGrantRequest = z.infer<typeof MediaGrantRequest>;

/* ── responses from the database ──────────────────────────────────────────── */

/**
 * `collection_preview()` returns jsonb, which the generator types as `Json` —
 * accurate and useless. Parsed rather than cast, so a change in that function's
 * shape surfaces here rather than as `undefined` rendered into a heading.
 *
 * Note what is absent: no counter, no contributor list, no "N people have
 * written". DESIGN.md §13 forbids the first, and the function deliberately
 * omits the second so a link cannot be used to enumerate the guest list.
 */
export const CollectionPreview = z.object({
	collection_id: z.uuid(),
	/**
	 * PROMPTS.md §5 — every prompt renders with the recipient's REAL NAME, never
	 * a pronoun. This is where that name comes from, and it is why the exchange
	 * response carries it: without it the client cannot render a single anchor.
	 */
	recipient_name: z.string().nullable(),
	recipient_locale: z.string().nullable(),
	occasion: z.string().nullable(),
	deadline_at: z.string().nullable(),
	prompts: z
		.array(z.object({ id: z.string(), category: z.string() }))
		.nullable()
		.transform((value) => value ?? [])
});
export type CollectionPreview = z.infer<typeof CollectionPreview>;

export const SubmitResult = z.object({
	item_id: z.uuid(),
	/**
	 * Returned exactly once, by the database, and never stored anywhere but the
	 * contributor's own device. Only its sha256 is in `item.receipt_token_hash`.
	 * It is the whole mechanism behind `consent_author_revocable` (FEATURES.md
	 * §3.1) — the contributor has no account and no other way back in.
	 */
	receipt_secret: z.string()
});
export type SubmitResult = z.infer<typeof SubmitResult>;

export const RevokeResult = z.object({ revoked: z.boolean() });
export type RevokeResult = z.infer<typeof RevokeResult>;
