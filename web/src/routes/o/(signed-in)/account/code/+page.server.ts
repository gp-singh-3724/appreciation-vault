import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { recoveryRpc } from '../_recovery';
import { issueRecoveryCode, readFactors, revokeRecoveryCode } from '$lib/server/recovery/store';
import { log } from '$lib/log';

/**
 * Issue, replace and revoke the recovery code.
 *
 * The shape of this screen is copied deliberately from `/o/c/[id]/share`, and
 * for the same reason: the value is shown EXACTLY ONCE and only a hash is
 * stored, so it can never be shown again.
 *
 * That has one consequence worth stating loudly, because getting it wrong here
 * would be worse than on the share screen: THE CODE IS NEVER MINTED ON A GET.
 * `data-sveltekit-preload-data="hover"` is on in app.html, so a hover over a
 * link to this page would otherwise silently issue a code — and issuing revokes
 * the previous one, which means a hover could invalidate the piece of paper in
 * somebody's drawer. It is only ever minted by an explicit POST.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	const factors = await readFactors(recoveryRpc(context));
	return {
		schemaMissing: factors.outcome === 'schemaMissing',
		hasCode: factors.outcome === 'ok' && factors.factors.hasRecoveryCode,
		codeIssuedAt: factors.outcome === 'ok' ? factors.factors.codeIssuedAt : null
	};
};

export const actions: Actions = {
	issue: async (event) => {
		const { context } = await requireOrganizer(event);
		const result = await issueRecoveryCode(recoveryRpc(context));

		if (result.outcome === 'schemaMissing') return fail(503, { problem: 'unavailable' as const });
		if (result.outcome === 'refused') return fail(400, { problem: 'refused' as const });

		// Presence and outcome only. The code itself is a secret of exactly the
		// same class as a link secret, and `$lib/log` throws in dev on any field
		// that could carry one.
		log('info', 'recovery_code_issued', { ok: true });

		// The only moment this value exists outside the person's own memory.
		return { code: result.code };
	},

	revoke: async (event) => {
		const { context } = await requireOrganizer(event);
		const result = await revokeRecoveryCode(recoveryRpc(context));
		if (result.outcome === 'schemaMissing') return fail(503, { problem: 'unavailable' as const });
		log('info', 'recovery_code_revoked', { had: result.had });
		return { revoked: true };
	}
};
