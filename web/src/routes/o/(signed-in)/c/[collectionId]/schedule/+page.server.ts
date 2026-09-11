import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../../_server/guard';
import {
	getCollection,
	listMessages,
	scheduleReveal,
	updateRevealIntent,
	RestError
} from '../../../../_server/data';
import { isKnownTimezone, timezoneOptions } from '../../../../_server/zones';
import { bookingStage } from '../../../../_server/booking';
import { countUndecided } from '$lib/components/organizer/moderation';
import { log } from '$lib/log';

/**
 * Booking the reveal.
 *
 * The product is free. Booking asks nothing of the organizer beyond having
 * something worth sending: once at least one message is approved, the reveal
 * can be booked, and once booked `app.execute_reveal()` fires it on the day
 * whether or not anyone is looking (TECH.md §7.1).
 *
 * The reveal intent stays editable up to the point of scheduling, and it is
 * edited as a TRIPLE — local date, local time, timezone — never as an instant
 * (FEATURES.md §3.1).
 */

export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	const collection = await getCollection(context, event.params.collectionId);
	const messages = await listMessages(context, event.params.collectionId, false);

	const stage = bookingStage({
		state: collection?.state ?? 'draft',
		hasApprovedMessages: messages.some((message) => message.moderationState === 'approved')
	});

	return {
		stage,
		approvedCount: messages.filter((message) => message.moderationState === 'approved').length,
		// `auto_held` is outstanding moderation, not a decision already taken.
		pendingCount: countUndecided(messages),
		timezones: timezoneOptions()
	};
};

export const actions: Actions = {
	/**
	 * The reveal intent, still a triple, still in the recipient's zone.
	 *
	 * EDITABLE ONLY UNTIL IT IS BOOKED. Once the collection is `scheduled` the
	 * reveal job is already in `app.scheduled_jobs` at a fixed `run_at`, and
	 * changing the triple here would move the sentence on the screen without
	 * moving the queue — only the nightly `app.recompute_reveal_instants()`
	 * re-syncs them. Between the edit and that run the page promises one day and
	 * the clock holds another, and moving a surprise reveal by accident is the
	 * unrecoverable failure FEATURES.md §3.1 and TECH.md §7.1 both name.
	 *
	 * The template already hides this form when locked, so the only way here is a
	 * tab opened before booking and submitted after. That is exactly the case a
	 * hidden form does not cover, so the action checks the state itself.
	 */
	intent: async (event) => {
		const { context } = await requireOrganizer(event);

		const collection = await getCollection(context, event.params.collectionId!);
		if (!collection) return fail(404, { problem: 'gone' as const });
		if (collection.state === 'scheduled' || collection.state === 'revealed') {
			return fail(409, { problem: 'already_booked' as const });
		}

		const form = await event.request.formData();

		const revealLocalDate = String(form.get('revealLocalDate') ?? '');
		const revealLocalTime = String(form.get('revealLocalTime') ?? '');
		const revealTimezone = String(form.get('revealTimezone') ?? '');

		if (
			!/^\d{4}-\d{2}-\d{2}$/.test(revealLocalDate) ||
			!/^\d{2}:\d{2}$/.test(revealLocalTime) ||
			!isKnownTimezone(revealTimezone)
		) {
			return fail(400, { problem: 'intent' as const });
		}

		try {
			await updateRevealIntent(context, event.params.collectionId!, {
				revealLocalDate,
				revealLocalTime,
				revealTimezone
			});
		} catch (error) {
			if (error instanceof RestError) return fail(400, { problem: 'refused' as const });
			throw error;
		}
		return { intentSaved: true };
	},

	/**
	 * Book it. After this the reveal is the clock's, and `app.execute_reveal()`
	 * fires it whether or not the organizer has finished reading and whether or
	 * not anybody is looking.
	 */
	schedule: async (event) => {
		const { context } = await requireOrganizer(event);
		try {
			const result = await scheduleReveal(context, event.params.collectionId!);
			log('info', 'organizer_reveal_scheduled', {
				already_revealed: result.alreadyRevealed
			});
			return { scheduled: true };
		} catch (error) {
			if (error instanceof RestError && error.isIllegalTransition) {
				// reveal_at is in the past, or the collection was cancelled.
				return fail(400, { problem: 'moment_passed' as const });
			}
			if (error instanceof RestError) return fail(400, { problem: 'refused' as const });
			throw error;
		}
	}
};
