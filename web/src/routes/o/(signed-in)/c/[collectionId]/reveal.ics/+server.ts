import { error, type RequestHandler } from '@sveltejs/kit';
import { isCollectionId, requireOrganizer } from '../../../../_server/guard';
import { getCollection, organizes } from '../../../../_server/data';
import { revealReminderCalendar } from '../../../../_server/ics';
import { log } from '$lib/log';

/**
 * The organizer's calendar entry for the day.
 *
 * Offered at schedule time, because booking the reveal is the moment the
 * organizer stops watching — and the one thing that still needs them is the one
 * thing the screens used to say they did not have to do. See the header of
 * `_server/ics.ts` for what the event may and may not say; the short version is
 * that it names nobody and counts nothing.
 *
 * A `+server.ts` runs no layout load, so the organizer guard and the id check
 * are repeated here — and so is the question of WHICH kind of signed-in person
 * this is. `collection_select_organizer` is not the only policy on that table:
 * `collection_select_recipient` (0002) lets the RECIPIENT read their own
 * collection once it has revealed, or at any time if it was never a surprise.
 * So "the row came back" does not mean "the caller organizes it", and this file
 * is the organizer's alone: an event telling somebody to send themselves a link
 * is nonsense at best, and on a non-surprise collection it would hand the
 * recipient a reminder about their own present. Organizer-ship is therefore
 * asked directly, and anything else is 404 — identical to an id that never
 * existed.
 *
 * No secret is in this response and none may ever be: the event points at the
 * collection's own page, where the reveal link is minted by an explicit POST and
 * shown once. A link in a calendar file would be a bearer secret sitting in
 * whatever cloud the organizer's calendar syncs to.
 */
export const GET: RequestHandler = async (event) => {
	const { context, personId } = await requireOrganizer(event);
	if (!isCollectionId(event.params.collectionId!)) error(404, 'No such collection.');

	const collection = await getCollection(context, event.params.collectionId!);
	if (!collection || collection.state === 'cancelled') error(404, 'No such collection.');
	if (!(await organizes(context, collection.id, personId))) error(404, 'No such collection.');

	const body = revealReminderCalendar({
		collectionId: collection.id,
		revealAt: collection.revealAt,
		collectionUrl: `${event.url.origin}/o/c/${collection.id}`
	});
	if (!body) error(404, 'No such collection.');

	// An id and nothing else. Never the recipient's name, never the instant.
	log('info', 'organizer_reveal_ics_served', { collection_id: collection.id });

	return new Response(body, {
		headers: {
			'content-type': 'text/calendar; charset=utf-8; method=PUBLISH',
			// The filename is read aloud by screen readers and sits in a Downloads
			// folder that other people in the house can see, so it names nobody.
			'content-disposition': 'attachment; filename="reveal.ics"',
			'cache-control': 'no-store, private',
			'referrer-policy': 'no-referrer'
		}
	});
};
