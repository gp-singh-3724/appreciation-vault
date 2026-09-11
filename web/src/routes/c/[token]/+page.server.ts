import type { Actions, PageServerLoad } from './$types';
import { fail } from '@sveltejs/kit';
import { log } from '$lib/log';
import { getLocale } from '$lib/paraglide/runtime';
import { DB_ANCHOR_ID } from '$lib/components/contribute/anchors';
import { bodyLangFrom } from '$lib/components/contribute/bodyLang';
import { correlationId } from '$lib/server/crypto';
import { ConfigError, serverConfig } from '$lib/server/env';
import { attachmentFromForm, type Attachment } from '$lib/server/media/attach';
import { commitAfterSubmit } from '$lib/server/media/commit';
import { mediaCommitterFor } from '$lib/server/media/commit.server';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import {
	collectionPreview,
	submitContribution,
	LinkUnavailable,
	TooManySubmissions
} from './rpc.server';

/**
 * The contributor flow. TECH.md §10: "This is the surface that decides whether
 * the product works."
 *
 * Three things this file is careful about, all of them product rules rather
 * than engineering taste:
 *
 * 1. NOTHING HERE JUDGES THE MESSAGE. The only rejection is an empty first
 *    field, which is the same rejection `submit_contribution` makes. The
 *    specificity nudge lives entirely in the browser (PROMPTS.md §4) because a
 *    server-side check is a block, and "a generic message is worth more than no
 *    message."
 * 2. NO MESSAGE CONTENT IN LOGS, EVER (TECH.md §6). Everything logged below is
 *    a status, an anchor id or a boolean. `$lib/log` throws in dev if a body
 *    field is ever passed to it.
 * 3. A DEAD LINK IS NOT AN ERROR PAGE. It renders a kind explanation on the
 *    same surface, not a stack trace and not a 404 — the person holding it did
 *    nothing wrong. `app.resolve_link` collapses "no such link", "revoked",
 *    "expired" and "full" into one indistinguishable 42501 so the endpoint is
 *    not a guessing oracle, and this load preserves that. It does NOT collapse
 *    an outage into it, though: see the comment in the catch.
 */

/** The path segment is a secret (TECH.md §6). Never prerender, never cache. */
export const prerender = false;

const VALID_ANCHOR_IDS: ReadonlySet<string> = new Set(Object.values(DB_ANCHOR_ID));

export const load: PageServerLoad = async ({ params }) => {
	log('info', 'contributor_link_opened', { token_length: params.token.length });

	try {
		const preview = await collectionPreview(params.token);
		return {
			available: true as const,
			recipientName: preview.recipientName,
			occasion: preview.occasion,
			revealLocalDate: preview.revealLocalDate,
			organizerName: preview.organizerName,
			offeredAnchorIds: preview.offeredAnchorIds,
			locale: getLocale()
		};
	} catch (err) {
		if (err instanceof LinkUnavailable) {
			log('info', 'contributor_link_unavailable', {});
			return { available: false as const, reason: 'closed' as const };
		}
		/*
		 * An outage is NOT a closed link, and saying otherwise costs a message:
		 * a contributor told the link is finished has no reason to come back,
		 * and this flow has exactly one shot at them. Only 42501 means closed.
		 */
		log('error', 'contributor_link_load_failed', {
			kind: err instanceof Error ? err.name : 'unknown'
		});
		return { available: false as const, reason: 'down' as const };
	}
};

/**
 * At most one attachment in v1 (STRATEGY.md §3, decision 7; the RPC enforces it
 * too), and it is a signed DESCRIPTOR from /c/<token>/media or nothing. The
 * three values `submit_contribution` records come out of the signature — the
 * server's own statement about bytes it stored — never out of the form. A
 * client-written `{ r2_key, mime, byte_size }` is refused; see
 * `$lib/server/media/attach.ts`.
 *
 * A photo that cannot be vouched for is dropped, never a reason to reject the
 * words it was attached to.
 */
async function attachment(
	raw: FormDataEntryValue | null,
	token: string,
	platform: App.Platform | undefined
): Promise<Attachment | null> {
	if (typeof raw !== 'string' || raw.length === 0) return null;
	let config;
	try {
		config = serverConfig(platform);
	} catch (err) {
		if (err instanceof ConfigError) {
			log('warn', 'contribution_media_dropped', { reason: 'unconfigured' });
			return null;
		}
		throw err;
	}
	// `p_consume = false`: binding the descriptor to its collection costs no slot.
	const { collectionId } = await collectionPreview(token);
	const { attachment, dropped } = await attachmentFromForm(config, raw, collectionId);
	if (dropped === 'invalid') log('warn', 'contribution_media_dropped', { reason: 'invalid' });
	return attachment;
}

export const actions: Actions = {
	default: async ({ request, params, platform, getClientAddress }) => {
		const form = await request.formData();

		/*
		 * FEATURES.md §4.6 — "write anything to this person" is an abuse vector.
		 * Same rule as the JSON path (/api/contribute/submit), keyed by link and
		 * address: one address cannot flood one vault and cannot fan out across
		 * many. The authoritative caps stay in the database (`max_submissions`,
		 * and the per-minute burst check inside `app.resolve_link()`). The key
		 * is a sha256 derivative of the link, never the secret itself.
		 */
		const verdict = await rateLimiterFor(platform).consume(
			`submit:${await correlationId(params.token)}:${getClientAddress()}`,
			RATE_LIMITS.submit
		);
		if (!verdict.allowed) return fail(429, { reason: 'busy' as const });

		const promptId = String(form.get('prompt_id') ?? '');
		const whatHappened = String(form.get('what_happened') ?? '');
		const whyItMattered = String(form.get('why_it_mattered') ?? '');
		const authorName = String(form.get('author_name') ?? '');
		const timezone = String(form.get('author_timezone') ?? '');

		/*
		 * The anchor has to be one the contributor was actually offered. The
		 * database checks this too, but doing it here means a malformed POST
		 * never reaches `app.resolve_link`, and so never burns a submission slot
		 * off `collection_link.max_submissions`.
		 *
		 * Rejecting the sentinels (`self.*`, `import.*`) is the point: they mean
		 * "self-authored or imported" and would mislabel the one measurement
		 * FEATURES.md §3.1 calls the highest-leverage thing this product learns.
		 */
		if (!VALID_ANCHOR_IDS.has(promptId)) {
			log('warn', 'contribution_rejected', { reason: 'unknown_anchor' });
			return fail(400, { reason: 'generic' as const });
		}

		/*
		 * THE ONLY CONTENT CHECK IN THE WHOLE FLOW, and it is a check for
		 * "is there anything at all", not for quality. Mirrors the 22023 that
		 * `submit_contribution` raises.
		 */
		if (whatHappened.trim().length === 0) {
			return fail(400, { reason: 'empty' as const });
		}

		let attached: Attachment | null = null;
		try {
			attached = await attachment(form.get('media'), params.token, platform);
		} catch (err) {
			if (err instanceof LinkUnavailable) return fail(403, { reason: 'link' as const });
			// Any other failure to vouch for the photo drops the photo, not the words.
			log('warn', 'contribution_media_dropped', {
				reason: err instanceof Error ? err.name : 'unknown'
			});
			attached = null;
		}

		try {
			const { receiptSecret } = await submitContribution({
				secret: params.token,
				promptId,
				whatHappened,
				whyItMattered,
				authorDisplayName: authorName,
				// `app.is_iana_timezone` validates it and falls back to the
				// collection's own zone, so a junk value is harmless.
				authorTimezone: timezone.length > 0 ? timezone : null,
				/*
				 * THE SCRIPT THAT WAS TYPED, not the locale of the page we
				 * happened to serve. `getLocale()` here could only ever emit
				 * `en` in production, so every Devanagari message written on
				 * the web was stamped English — and `body_lang` is the only
				 * selector for the reading face on Android, the `lang=` on the
				 * card, and the corpus label for Stage 0. See `bodyLang.ts`;
				 * the UI locale is the fallback and nothing more.
				 */
				bodyLang: bodyLangFrom([whatHappened, whyItMattered], getLocale()),
				media: attached ? [attached.args] : []
			});

			// The words are written. Promote the photo, and never un-succeed the
			// write over it — `commitAfterSubmit` logs and does not throw.
			if (attached) {
				await commitAfterSubmit(mediaCommitterFor(platform), {
					r2Key: attached.args.r2_key,
					contentHashHex: attached.contentHashHex,
					byteSize: attached.args.byte_size
				});
			}

			return { sent: true as const, receiptSecret };
		} catch (err) {
			if (err instanceof LinkUnavailable) return fail(403, { reason: 'link' as const });
			if (err instanceof TooManySubmissions) return fail(429, { reason: 'busy' as const });
			log('error', 'contribution_submit_failed', {
				kind: err instanceof Error ? err.name : 'unknown'
			});
			return fail(502, { reason: 'generic' as const });
		}
	}
};
