import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../_server/guard';
import { listCollections } from '../_server/data';

/**
 * The organizer's own collections.
 *
 * This is a LIST, not a feed (DESIGN.md §13). It shows things this person
 * started, ordered by the date each one matters on, and nothing else: no
 * activity, no "3 new", no dot. Whether messages have arrived is answered on
 * the collection's own screen, in a sentence.
 */
export const load: PageServerLoad = async (event) => {
	const { context, personId } = await requireOrganizer(event);
	return {
		collections: await listCollections(context, personId),
		/** Set by /o/account/claim on the redirect after a successful claim. */
		justClaimed: event.url.searchParams.get('claimed') === '1'
	};
};
