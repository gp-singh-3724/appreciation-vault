import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { clearPersonId } from '../_session';
import { recoveryRpc } from '../_recovery';
import { claimVault, isPlausibleCode } from '$lib/server/recovery/store';
import { log } from '$lib/log';

/**
 * Claim a vault somebody made for you.
 *
 * This is the gap FEATURES.md §3 leaves open and nothing else closes.
 * `create_collection` (0005) creates a `person` with `auth_user_id IS NULL` and
 * a vault they own, because the recipient is usually a surprise and has never
 * heard of this product. Everything the contributors write lands in that vault.
 * Without a handover, it is a room with no key.
 *
 * The recipient signs in normally — a fresh magic link to any address — which
 * gives them an empty account, and then redeems the code here. Same machinery
 * as `../recover`, different door: see `$lib/server/recovery/schema.sql`.
 *
 * ── The one asymmetry with recovery, and it matters ─────────────────────────
 *
 * A handover code may NOT displace an account that already holds the vault.
 * The code is minted by an organizer, and an organizer must never be able to
 * take a vault back from a recipient who has since signed in — not through a
 * stale code, and not through a race between minting and redeeming. The
 * database enforces it (`app.adopt_person`'s `p_may_displace` is false here),
 * and it surfaces as `claimed_by_other`.
 */
export const load: PageServerLoad = async (event) => {
	await requireOrganizer(event);
	return {};
};

export const actions: Actions = {
	default: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();
		const typed = String(form.get('code') ?? '');

		if (!isPlausibleCode(typed)) {
			return fail(400, { outcome: 'no_such_code' as const });
		}

		const result = await claimVault(recoveryRpc(context), typed);

		if (result.outcome === 'schemaMissing') {
			return fail(503, { outcome: 'unavailable' as const });
		}

		if (result.outcome === 'adopted') {
			// See `../_session.ts`: the cached person id names a row that this
			// operation has just deleted.
			clearPersonId(event);
			log('info', 'vault_claimed', { ok: true });
			return { outcome: 'adopted' as const };
		}

		if (result.outcome === 'already_yours') {
			return { outcome: 'already_yours' as const };
		}

		log('info', 'vault_claim_refused', { reason: result.reason });
		return fail(400, { outcome: result.reason });
	}
};
