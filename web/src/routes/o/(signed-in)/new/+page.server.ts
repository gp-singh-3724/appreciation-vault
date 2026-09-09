import { fail, redirect, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../_server/guard';
import { createCollection, RestError } from '../../_server/data';
import { isKnownTimezone, suggestedTimezone, timezoneOptions } from '../../_server/zones';
import { log } from '$lib/log';

/**
 * Create a collection. STRATEGY.md §4: "recipient's name, birthday, a photo, a
 * deadline."
 *
 * THE ONE THING THAT MUST NOT BE GOT WRONG. The reveal is captured as
 * `(local_date, local_time, timezone)` IN THE RECIPIENT'S TIMEZONE and sent
 * that way. No instant is computed in this file, in the browser, or anywhere
 * between here and Postgres. A bare instant bakes in whatever offset the
 * organizer's machine believed on the day they filled the form in, and
 * FEATURES.md §3.1 plus TECH.md §7.1 both call the resulting wrong-day reveal
 * unrecoverable.
 *
 * The deadline goes the same way — a local date in the recipient's zone, turned
 * into an instant by the database.
 */
export const load: PageServerLoad = async (event) => {
	await requireOrganizer(event);
	return {
		timezones: timezoneOptions(),
		suggestedTimezone: suggestedTimezone(event.platform?.cf?.timezone)
	};
};

/** `collection.occasion` is checked against `^[a-z][a-z0-9_]{1,31}$` in 0001. */
const OCCASIONS = ['birthday'] as const;

type Problem =
	| 'name'
	| 'reveal_date'
	| 'reveal_time'
	| 'timezone'
	| 'deadline_after_reveal'
	| 'occasion'
	| 'refused'
	| 'not_available';

function problem(code: Problem, values: Record<string, string>) {
	return fail(400, { problem: code, values });
}

export const actions: Actions = {
	default: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();

		const recipientName = String(form.get('recipientName') ?? '').trim();
		const occasion = String(form.get('occasion') ?? 'birthday');
		const revealLocalDate = String(form.get('revealLocalDate') ?? '');
		const revealLocalTime = String(form.get('revealLocalTime') ?? '09:00');
		const recipientTimezone = String(form.get('recipientTimezone') ?? '');
		const deadlineLocalDate = String(form.get('deadlineLocalDate') ?? '').trim();
		const surprise = form.get('surprise') !== null;

		// Echoed back so a rejected form never loses what was typed. The name is
		// a person's name, so it is on the log's forbidden-field list and appears
		// only here, in the response to its own author.
		const values = {
			recipientName,
			occasion,
			revealLocalDate,
			revealLocalTime,
			recipientTimezone,
			deadlineLocalDate,
			surprise: surprise ? 'on' : ''
		};

		// `person.display_name` is checked as 1..120 after trimming.
		if (recipientName.length < 1 || recipientName.length > 120) {
			return problem('name', values);
		}
		if (!(OCCASIONS as readonly string[]).includes(occasion)) {
			return problem('occasion', values);
		}
		if (!/^\d{4}-\d{2}-\d{2}$/.test(revealLocalDate)) {
			return problem('reveal_date', values);
		}
		if (!/^\d{2}:\d{2}$/.test(revealLocalTime)) {
			return problem('reveal_time', values);
		}
		if (!isKnownTimezone(recipientTimezone)) {
			return problem('timezone', values);
		}
		if (deadlineLocalDate) {
			if (!/^\d{4}-\d{2}-\d{2}$/.test(deadlineLocalDate)) {
				return problem('deadline_after_reveal', values);
			}
			// String comparison is correct for ISO dates and, unlike a Date, cannot
			// drift by a day depending on where the comparison runs.
			if (deadlineLocalDate > revealLocalDate) {
				return problem('deadline_after_reveal', values);
			}
		}

		let collectionId: string;
		try {
			collectionId = await createCollection(context, {
				recipientName,
				recipientTimezone,
				recipientLocale: 'en',
				occasion,
				revealLocalDate,
				revealLocalTime,
				deadlineLocalDate: deadlineLocalDate || null,
				surprise
			});
		} catch (error) {
			if (error instanceof RestError && error.isMissingFunction) {
				/*
				 * `public.create_collection` is not in this deployment's schema. The
				 * required migration is quoted in full in _server/data.ts — the four
				 * writes cannot be done from a client under the RLS of 0002 (a
				 * recipient has no account, so `person_insert_self` refuses), and
				 * they need to be one transaction in any case.
				 */
				log('error', 'organizer_create_collection_rpc_missing', {});
				return fail(503, { problem: 'not_available' as Problem, values });
			}
			if (error instanceof RestError) {
				log('warn', 'organizer_create_collection_refused', { status: error.status });
				return fail(400, { problem: 'refused' as Problem, values });
			}
			throw error;
		}

		// Straight to the link. The collection is worth nothing until it is shared,
		// and STRATEGY.md §4 puts "get a link" immediately after "create".
		redirect(303, `/o/c/${collectionId}/share?fresh=1`);
	}
};
