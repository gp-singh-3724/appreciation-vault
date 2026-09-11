import { fail, redirect, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { clearPersonId } from '../_session';
import { recoveryRpc } from '../_recovery';
import { claimVault, parsePresented, type ClaimPresented } from '$lib/server/recovery/store';
import { revealSecretFrom } from '$lib/server/reveal/secret';
import { log } from '$lib/log';

/**
 * Claim the vault somebody made for you — "keep these in the app".
 *
 * This is the gap FEATURES.md §3 leaves open and 0010 closes.
 * `create_collection` (0005) creates a `person` with `auth_user_id IS NULL` and
 * a vault they own, because the recipient is usually a surprise and has never
 * heard of this product. Everything the contributors write lands in that vault
 * and the reveal shows it on the web; the Android app — the product — can only
 * sync a vault whose person row is bound to an account. This binds it.
 *
 * ── The proof of possession is the reveal link ──────────────────────────────
 *
 * There is nothing else a person who has never touched the product could
 * hold. So: sign in (a magic link to any mailbox, or Google), arrive here with
 * the reveal secret, and `claim_vault` binds `auth.uid()` to the person row the
 * link names. Once. A second claim on a person row already bound to another
 * account is refused (AV003) — that is what stops a leaked link stealing a
 * vault after the real recipient has it. Before the first claim a leaked link
 * IS claim authority; the organizer's collection page shows who claimed, and
 * can revoke a link that went astray. The full statement of what this does and
 * does not protect against is the header of `0010_vault_claim.sql`.
 *
 * A handover code (AVH-…, minted by the organizer from /o/account/handover)
 * is the spare key for a recipient who lost the link. Same row, same rule.
 *
 * ── Where the secret travels, and where it does not ─────────────────────────
 *
 * The reveal page links here with `?token=<secret>`. Through sign-in it rides
 * in the httpOnly return-to cookie (`o/_server/auth.ts`) — never in the
 * sign-in URL, never in GoTrue's `redirect_to`. On this page it is READ FROM
 * THE QUERY BY THE ACTION and never written into the HTML: the form has no
 * hidden field, it posts to the URL it is already on. Nothing here logs it
 * (`$lib/log` refuses a field called `token`), and a success redirects away
 * from this URL so it does not sit under the person's thumb afterwards.
 *
 * Nothing is shown before the bind: `claim_vault` returns ids, and every read
 * a claimant can then make is RLS on the row that was just bound.
 */
export const load: PageServerLoad = async (event) => {
	await requireOrganizer(event);
	const token = event.url.searchParams.get('token');
	return {
		// Whether a well-shaped secret arrived with the request; never the
		// secret. The page renders one button in that case and a field
		// otherwise.
		arrivedWithLink: token !== null && revealSecretFrom(token) !== null
	};
};

/**
 * What the person presented: the URL's token first (always a reveal secret —
 * it came from the reveal page), the typed field second (a code or a pasted
 * link, classified by `parsePresented`, whose ordering matters).
 */
function presented(url: URL, typed: string): ClaimPresented | null {
	const fromUrl = url.searchParams.get('token');
	if (fromUrl !== null) {
		const secret = revealSecretFrom(fromUrl);
		if (secret !== null) return { kind: 'reveal', secret };
	}
	return parsePresented(typed);
}

export const actions: Actions = {
	default: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();
		const typed = String(form.get('code') ?? '');

		const claim = presented(event.url, typed);
		// Shape only, and a courtesy rather than a check — the database answers
		// identically for a wrong secret, a spent one and a revoked one.
		if (claim === null) return fail(400, { outcome: 'no_such_code' as const });

		const result = await claimVault(recoveryRpc(context), claim);

		if (result.outcome === 'adopted') {
			// See `../_session.ts`: the cached person id names the empty row this
			// operation has just released.
			clearPersonId(event);
			log('info', 'vault_claimed', { via: claim.kind });
			// Away from the URL that carries the secret, and onto the home that
			// now has the vault behind it.
			redirect(303, '/o?claimed=1');
		}

		if (result.outcome === 'already_yours') {
			return { outcome: 'already_yours' as const };
		}

		log('info', 'vault_claim_refused', { reason: result.reason, via: claim.kind });
		return fail(400, { outcome: result.reason });
	}
};
