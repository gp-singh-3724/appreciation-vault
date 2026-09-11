import { fail, redirect, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../_server/guard';
import {
	createCollection,
	listPastRecipients,
	RestError,
	type PastRecipient
} from '../../_server/data';
import {
	isKnownTimezone,
	localMomentHasPassed,
	suggestedTimezone,
	timezoneOptions
} from '../../_server/zones';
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
 *
 * ── DOOR A — "this is for someone you have collected for before" ────────────
 *
 * `create_collection` used to mint a fresh person AND a fresh vault every time,
 * unconditionally, while `0001_schema.sql:211` declares one vault per person.
 * Both can only be true if a person receives at most one collection in their
 * life — which is exactly the thing `STRATEGY.md` §3 says the product is for
 * ("the only occasion that fills the same vault again next year").
 *
 * So a collection may now be pointed at a person the organizer has ALREADY
 * collected for. No claim step, no row moves anywhere: the messages are written
 * straight into the vault that person already holds, and if they have an
 * account, their phone syncs them the ordinary way.
 *
 * THE SECURITY SHAPE, which is not negotiable (`0008` §4 closed the
 * write-into-an-existing-vault door on creation and this must not reopen it):
 *
 *   * the organizer picks from a LIST of their own past recipients. There is no
 *     search box, no autocomplete, no vault-id field and no lookup of any kind —
 *     `listPastRecipients()` takes no parameter at all.
 *   * a person id that comes back up from the form is checked against that same
 *     list here before it is sent, so a hand-rolled POST naming a stranger's
 *     person id is rejected in this file...
 *   * ...and `create_collection` checks it AGAIN against
 *     `collection.organizer_person_id`, because a check in a form action is a
 *     courtesy and a check in SQL is the enforcement.
 *   * an organizer with no past recipients never sees the option exist.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	return {
		timezones: timezoneOptions(),
		suggestedTimezone: suggestedTimezone(event.platform?.cf?.timezone),
		/**
		 * Empty means "the option does not appear", whether that is because this
		 * organizer has never collected for anyone or because the deployment does
		 * not have the function yet. Both render identically and neither is an
		 * error the organizer has to read about.
		 */
		pastRecipients: await listPastRecipients(context)
	};
};

/** `collection.occasion` is checked against `^[a-z][a-z0-9_]{1,31}$` in 0001. */
const OCCASIONS = ['birthday'] as const;

type Problem =
	| 'name'
	| 'reveal_date'
	| 'reveal_time'
	| 'reveal_passed'
	| 'timezone'
	| 'deadline_after_reveal'
	| 'occasion'
	| 'no_such_recipient'
	| 'refused'
	| 'not_available';

function problem(code: Problem, values: Record<string, string>) {
	return fail(400, { problem: code, values });
}

export const actions: Actions = {
	default: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();

		const occasion = String(form.get('occasion') ?? 'birthday');
		const revealLocalDate = String(form.get('revealLocalDate') ?? '');
		const revealLocalTime = String(form.get('revealLocalTime') ?? '09:00');
		const recipientTimezone = String(form.get('recipientTimezone') ?? '');
		const deadlineLocalDate = String(form.get('deadlineLocalDate') ?? '').trim();
		const surprise = form.get('surprise') !== null;
		const chosenPersonId = String(form.get('recipientPersonId') ?? '').trim();

		/*
		 * DOOR A, RE-VERIFIED SERVER-SIDE.
		 *
		 * A radio button is a suggestion. What makes this safe is that the id is
		 * resolved back to a row of THIS organizer's own past recipients before
		 * anything is done with it — so a POST carrying a stranger's person id
		 * finds nothing and is answered exactly as a typo would be. The database
		 * makes the same check again inside `create_collection`.
		 *
		 * The list is re-read rather than trusted from `load`'s data: a form can
		 * be replayed hours later against an organizer whose access has changed.
		 */
		let target: PastRecipient | null = null;
		if (chosenPersonId) {
			const past = await listPastRecipients(context);
			target = past.find((person) => person.personId === chosenPersonId) ?? null;
			if (target === null) {
				return fail(400, {
					problem: 'no_such_recipient' as Problem,
					values: {
						recipientName: '',
						occasion,
						revealLocalDate,
						revealLocalTime,
						recipientTimezone,
						deadlineLocalDate,
						surprise: surprise ? 'on' : '',
						recipientPersonId: ''
					}
				});
			}
		}

		/*
		 * The name is NOT taken from the form for an existing recipient. It is
		 * read off the person row they already have, so a collection for someone
		 * who already exists here can never rename them — and the name field is
		 * not even rendered in that branch.
		 */
		const recipientName = target
			? target.displayName
			: String(form.get('recipientName') ?? '').trim();

		// Echoed back so a rejected form never loses what was typed. The name is
		// a person's name, so it is on the log's forbidden-field list and appears
		// only here, in the response to its own author.
		const values = {
			recipientName: target ? '' : recipientName,
			occasion,
			revealLocalDate,
			revealLocalTime,
			recipientTimezone,
			deadlineLocalDate,
			surprise: surprise ? 'on' : '',
			recipientPersonId: target?.personId ?? ''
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
		/*
		 * A MOMENT THAT HAS ALREADY GONE BY, CAUGHT HERE RATHER THAN THREE SCREENS
		 * LATER. Only the FORMAT of these two fields was checked, so a date already
		 * past was accepted — and `public.schedule_reveal` raises 22023 for a
		 * reveal_at in the past, which means the collection could be created, shared
		 * with forty relatives and filled with messages, and then never booked at
		 * all. The organizer would meet that on the schedule screen, as "that day
		 * and time have already gone by", with the link already out.
		 *
		 * Judged in the RECIPIENT's zone, which is the zone the reveal fires in: for
		 * an organizer in London booking 09:00 in Chennai, "today" is a different
		 * question in the two places for four and a half hours of every day, and the
		 * recipient's answer is the one Postgres will use.
		 */
		if (localMomentHasPassed(revealLocalDate, revealLocalTime, recipientTimezone)) {
			return problem('reveal_passed', values);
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
				recipientLocale: target?.locale ?? 'en',
				occasion,
				revealLocalDate,
				revealLocalTime,
				deadlineLocalDate: deadlineLocalDate || null,
				surprise,
				recipientPersonId: target?.personId ?? null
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
			if (error instanceof RestError && target !== null && error.isForbidden) {
				/*
				 * The database's own Door A scope check said no, after this file's
				 * said yes. That is either a race (the collection that made them a
				 * past recipient was removed between the two reads) or a bug in one
				 * of the two checks — and in both cases the honest thing is to send
				 * the organizer back to a list that no longer contains that person,
				 * not to tell them "the database would not accept that".
				 */
				log('warn', 'organizer_create_collection_scope_refused', { status: error.status });
				return problem('no_such_recipient', { ...values, recipientPersonId: '' });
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
