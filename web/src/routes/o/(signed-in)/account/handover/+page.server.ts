import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer, isCollectionId } from '../../../_server/guard';
import { listCollections } from '../../../_server/data';
import { recoveryRpc } from '../_recovery';
import { createVaultClaim } from '$lib/server/recovery/store';
import { log } from '$lib/log';

/**
 * Hand a vault over to the person it was made for.
 *
 * The spare key. `create_collection` (0005) makes a person with no account and
 * a vault they own; everything the contributors write goes into it. The
 * ordinary way that vault reaches them is the reveal link (0010: the link is
 * the claim authority, "keep these in the app" on the reveal page). This is
 * for a recipient who has lost that link, or never got it: a code they type on
 * /o/account/claim instead. It is a `recipient_link` of kind `handover` — it
 * claims exactly as the link does, and it never opens the reveal page.
 *
 * ── Why the list is not filtered to "recipients without an account" ─────────
 *
 * Because this surface cannot know. `person.auth_user_id` is deliberately not
 * in the SELECT grant of 0002 — there is no way to look a person up by their
 * account, which is exactly the property that stops the organizer surface from
 * being an account-existence oracle. So every collection is listed, and the
 * database answers `already_has_account` when a handover would be wrong. That
 * answer is a plain sentence here, not an error.
 *
 * ── Why the code is never minted on a GET ───────────────────────────────────
 *
 * Same reason as `/o/c/[id]/share` and `../code`: minting revokes the previous
 * live claim for that vault, and `data-sveltekit-preload-data="hover"` would
 * otherwise let a hover invalidate a code somebody has already been given.
 */
export const load: PageServerLoad = async (event) => {
	const { context, personId } = await requireOrganizer(event);
	return { collections: await listCollections(context, personId) };
};

export const actions: Actions = {
	default: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();
		const collectionId = String(form.get('collectionId') ?? '');
		const recipientName = String(form.get('recipientName') ?? '');

		if (!isCollectionId(collectionId)) return fail(400, { outcome: 'refused' as const });

		const result = await createVaultClaim(recoveryRpc(context), collectionId);

		if (result.outcome === 'alreadyHasAccount') {
			return fail(400, { outcome: 'already_has_account' as const, recipientName });
		}
		if (result.outcome === 'refused') {
			return fail(400, { outcome: 'refused' as const });
		}

		log('info', 'vault_handover_minted', { ok: true });
		// Shown exactly once, like every other secret on this surface.
		return { outcome: 'issued' as const, code: result.code, recipientName };
	}
};
