import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../_server/guard';
import { select } from '../../_server/rest';
import { recoveryRpc } from './_recovery';
import { readFactors } from '$lib/server/recovery/store';

/**
 * Account and recovery.
 *
 * TECH.md §7 names this one of the three things that actually break at scale,
 * and the worst kind of support ticket in the product: "Someone locked out of a
 * vault containing messages from a person who has died is not a normal ticket.
 * Account recovery deserves real design attention, well before it is needed."
 *
 * This screen is that attention. It does two things and no more:
 *
 *   1. States plainly what each way back in can and cannot recover. Not
 *      reassurance — the actual limits, including the ones that are bad news.
 *   2. Lets the person set up the second way in, before they need it.
 *
 * DESIGN.md §13 applies here as everywhere: no badge, no "security score", no
 * nagging. It is a page of sentences and two links.
 */
export const load: PageServerLoad = async (event) => {
	const { context, personId } = await requireOrganizer(event);
	const factors = await readFactors(recoveryRpc(context));

	// Does anything in this vault come back sealed?
	//
	// 0006 replaces `item.body` with `item.body_sealed` once a vault is
	// resealed, and `export_vault` carries both columns through — so for a
	// sealed vault the download contains ciphertext this app cannot open
	// (export/+server.ts explains why at length, and where the seam is). The
	// export card must not promise a file that opens with no account when part
	// of it does not, so the page asks rather than assumes.
	//
	// Three states, not two. `null` is "could not tell", and the card then
	// promises nothing about readability rather than guessing in either
	// direction. No count is exposed anywhere: DESIGN.md §13, no counters.
	let exportSealed: boolean | null = null;
	try {
		const sealed = await select<{ id: string }>(
			context,
			'item',
			'select=id&body_sealed=not.is.null&limit=1',
			'export.sealed'
		);
		exportSealed = sealed.length > 0;
	} catch {
		// Already logged with a status and a code by rest.ts, and never with a
		// body. A failure here is not worth breaking the account page over —
		// every other way back in is still on it.
		exportSealed = null;
	}

	return {
		personId,
		// `schemaMissing` is a deployment state, not a user error. The page says
		// so in plain words rather than showing a broken form; see schema.sql.
		schemaMissing: factors.outcome === 'schemaMissing',
		factors: factors.outcome === 'ok' ? factors.factors : null,
		exportSealed
	};
};
