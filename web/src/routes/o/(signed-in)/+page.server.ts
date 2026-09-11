import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../_server/guard';
import { listCollections } from '../_server/data';
import { isRevealDayIn, localMomentHasPassed } from '../_server/zones';

/**
 * The organizer's own collections.
 *
 * This is a LIST, not a feed (DESIGN.md §13). It shows things this person
 * started, ordered by the date each one matters on, and nothing else: no
 * activity, no "3 new", no dot. Whether messages have arrived is answered on
 * the collection's own screen, in a sentence.
 *
 * ONE EXCEPTION, AND IT IS NOT A BADGE. A collection whose day is TODAY — today
 * in the RECIPIENT's zone, which is the only zone the reveal is about — says so
 * in its own sentence, because the reveal unlocks the messages and nothing
 * reaches the recipient until the organizer sends them the link. An organizer in
 * London collecting for a grandmother in Chennai is the ordinary case here
 * (`_server/zones.ts`), so the day arrives at 03:30 their time and the list is
 * where they see it. It is still a sentence, there is still no count, and
 * nothing on this screen is marked urgent, late or overdue.
 */
export const load: PageServerLoad = async (event) => {
	const { context, personId } = await requireOrganizer(event);
	const collections = await listCollections(context, personId);

	return {
		collections: collections.map((collection) => ({
			...collection,
			/** Today, where they are. */
			isRevealDay: isRevealDayIn(collection.revealLocalDate, collection.revealTimezone),
			/** The moment named by the intent has gone by in their zone. */
			momentPassed: localMomentHasPassed(
				collection.revealLocalDate,
				collection.revealLocalTime,
				collection.revealTimezone
			)
		})),
		/** Set by /o/account/claim on the redirect after a successful claim. */
		justClaimed: event.url.searchParams.get('claimed') === '1'
	};
};
