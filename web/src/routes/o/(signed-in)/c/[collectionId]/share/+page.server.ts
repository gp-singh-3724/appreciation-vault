import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../../_server/guard';
import {
	getCollection,
	listLinks,
	mintLink,
	revokeLink,
	setCollectionState,
	RestError
} from '../../../../_server/data';
import { log } from '$lib/log';

/**
 * The share link. TECH.md §6:
 *
 *   > "Contributor links carry an opaque secret, not a JWT. Only its hash is
 *   > stored; it is exchanged server-side for a short-lived scoped token. A JWT
 *   > is bound to a signing secret that must be rotatable after any incident —
 *   > and rotating it would dead-link every collection in every WhatsApp thread
 *   > at once."
 *
 * Two consequences that shape this whole screen:
 *
 * 1. THE SECRET IS SHOWN EXACTLY ONCE. `create_collection_link` returns it and
 *    stores only the sha256, so there is no "show link again" and there never
 *    can be. A lost link is re-minted, not recovered. The link is therefore
 *    never minted on a GET — `data-sveltekit-preload-data="hover"` is on in
 *    app.html, so a hover over a link to this page would mint one nobody asked
 *    for. It is only ever minted by an explicit POST.
 *
 * 2. IT IS NEVER LOGGED, NEVER STORED HERE, AND NEVER PUT IN A QUERY STRING.
 *    `src/lib/log.ts` already throws in dev on a field called `token`; this
 *    module simply never has occasion to try.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	return {
		// Metadata only — the hash is withheld from the SELECT grant in 0002 and
		// the secret was never stored to begin with.
		links: await listLinks(context, event.params.collectionId),
		fresh: event.url.searchParams.get('fresh') === '1'
	};
};

export const actions: Actions = {
	mint: async (event) => {
		const { context } = await requireOrganizer(event);
		const collectionId = event.params.collectionId!;

		let minted;
		try {
			minted = await mintLink(context, collectionId);
		} catch (error) {
			if (error instanceof RestError) {
				log('warn', 'organizer_link_mint_refused', { status: error.status });
				return fail(400, { problem: 'refused' as const });
			}
			throw error;
		}

		// A collection with a live link is collecting, by definition. The
		// transition is guarded in 0003 and replaying it is a no-op.
		const collection = await getCollection(context, collectionId);
		if (collection?.state === 'draft') {
			try {
				await setCollectionState(context, collectionId, 'collecting');
			} catch (error) {
				if (!(error instanceof RestError)) throw error;
				// The link exists and works; the state label is cosmetic next to that.
				log('warn', 'organizer_state_transition_refused', { status: error.status });
			}
		}

		// The only time this value exists anywhere outside Postgres' sha256.
		log('info', 'organizer_link_minted', { collection_present: true });
		return { secret: minted.secret };
	},

	revoke: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();
		const linkId = String(form.get('linkId') ?? '');
		if (!linkId) return fail(400, { problem: 'refused' as const });

		try {
			await revokeLink(context, linkId);
		} catch (error) {
			if (error instanceof RestError) return fail(400, { problem: 'refused' as const });
			throw error;
		}
		return { revoked: true };
	}
};
