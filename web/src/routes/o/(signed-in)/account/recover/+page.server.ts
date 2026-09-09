import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { clearPersonId } from '../_session';
import { recoveryRpc } from '../_recovery';
import { isPlausibleCode, redeemRecoveryCode } from '$lib/server/recovery/store';
import { log } from '$lib/log';

/**
 * Redeem a recovery code.
 *
 * ── Why this page requires you to be signed in, which looks backwards ───────
 *
 * Being locked out and then being asked to sign in reads like a joke. It is
 * not: sign in with ANY mailbox you can reach today — a brand new one is fine —
 * and then redeem the code here. The sign-in gives you an empty account; the
 * code moves your real vault onto it and throws the empty one away.
 *
 * The alternative — a code you type while signed out, which logs you in — needs
 * either a fourth function granted to `anon` (0003: the three granted to anon
 * "are the complete unauthenticated surface of this database") or a
 * service-role key inside an edge worker that also serves unauthenticated
 * links, which `o/_server/config.ts` rules out. Neither is worth it, because
 * this shape gives the same result with no new attack surface at all. The full
 * argument is at the top of `$lib/server/recovery/schema.sql`.
 *
 * ── Why there is no rate limit here ─────────────────────────────────────────
 *
 * The code is 120 bits and is looked up by sha256, so guessing is not a threat
 * model, it is arithmetic. What IS guarded is the cost of getting it wrong:
 * a refusal never spends the code, so somebody who tries from the wrong browser
 * has not destroyed their only way back in.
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

		// Length only, and it is a courtesy rather than a check — a typo should
		// say "that code does not work", not tell an attacker they got warmer.
		if (!isPlausibleCode(typed)) {
			return fail(400, { outcome: 'no_such_code' as const });
		}

		const result = await redeemRecoveryCode(recoveryRpc(context), typed);

		if (result.outcome === 'schemaMissing') {
			return fail(503, { outcome: 'unavailable' as const });
		}

		if (result.outcome === 'adopted') {
			// The person id cookie now names a person row that has just been
			// deleted. Leaving it would make every subsequent load look up a
			// stranger's id and 404 — clearing it sends the next request back
			// through `resolvePersonId`, which reads the vault they now own.
			clearPersonId(event);
			log('info', 'recovery_code_redeemed', { ok: true });
			return { outcome: 'adopted' as const };
		}

		if (result.outcome === 'already_yours') {
			return { outcome: 'already_yours' as const };
		}

		log('info', 'recovery_code_refused', { reason: result.reason });
		return fail(400, { outcome: result.reason });
	}
};
