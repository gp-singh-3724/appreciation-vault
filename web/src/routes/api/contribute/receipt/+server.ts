/**
 * POST /api/contribute/receipt — the author taking their own message back.
 *
 * In:  { "receipt_secret": "..." }
 * Out: { "revoked": true | false }
 *
 * This is the other half of `consent_author_revocable` (FEATURES.md §3.1). The
 * contributor has no account and never will (TECH.md §8), so the receipt handed
 * back at submit time is their only way in. Only its sha256 is stored, exactly
 * like the link secret.
 *
 * ── Why it does not need a session ────────────────────────────────────────
 *
 * The receipt IS the authorisation, and it long outlives any session: someone
 * may change their mind a week later, from a different phone, having closed the
 * tab. Requiring the collection link as well would mean a contributor who
 * deleted the WhatsApp message can no longer withdraw what they wrote.
 *
 * ── Why a failure is `{ revoked: false }` and not an error ────────────────
 *
 * `revoke_by_receipt()` returns a plain false rather than raising, so the
 * endpoint is not a probe for valid receipts, and this route preserves that: an
 * unknown receipt, an already-revoked item and an item whose author-revocable
 * consent was withdrawn all answer identically.
 */

import type { RequestHandler } from './$types';
import { serverConfig } from '$lib/server/env';
import { ApiError, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { log } from '$lib/log';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { ReceiptRequest, RevokeResult, RevokeRpcArgs } from '$lib/server/schemas';
import { rpc } from '$lib/server/supabase';

export const POST: RequestHandler = ({ request, url, platform, getClientAddress }) =>
	handle('contribute.receipt', async () => {
		requireSameOrigin(request, url);

		// Receipts are as unguessable as link secrets, but an unlimited oracle is
		// still an oracle.
		const limiter = rateLimiterFor(platform);
		const verdict = await limiter.consume(
			`receipt:${getClientAddress()}`,
			RATE_LIMITS.receipt
		);
		if (!verdict.allowed) throw new ApiError('too_many_requests', verdict.retryAfter);

		const parsed = ReceiptRequest.safeParse(await readJson(request));
		if (!parsed.success) throw new ApiError('bad_request');

		const raw = await rpc(
			serverConfig(platform),
			'revoke_by_receipt',
			RevokeRpcArgs.parse({ p_receipt_secret: parsed.data.receipt_secret })
		);

		const result = RevokeResult.safeParse(raw);
		if (!result.success) {
			log('error', 'contribute.revoke_unparseable', {});
			throw new ApiError('server_error');
		}

		// Whether it matched is not logged either: a true/false here, correlated
		// with a timestamp, is a small oracle of its own.
		log('info', 'contribute.receipt_used', {});

		return json({ revoked: result.data.revoked });
	});
