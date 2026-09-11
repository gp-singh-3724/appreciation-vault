import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../../_server/guard';
import {
	getCollection,
	listMessages,
	moderateItem,
	setCollectionState,
	RestError
} from '../../../../_server/data';
import { reviewAuthority } from '../../../../_server/review-authority';
import { log } from '$lib/log';

/**
 * MODERATION. FEATURES.md §4.6, and the reason it is a v1 non-negotiable:
 *
 *   > "A 'write anything to this person' link is an abuse vector. This is not
 *   > optional work."
 *
 * The organizer reads every message and decides whether it goes. Four things
 * this route holds to:
 *
 * 1. AUTHORITY ENDS PER MESSAGE, AT THAT MESSAGE'S REVEAL — NOT AT THE
 *    COLLECTION'S. This is the database's own rule and it is deliberate:
 *    `item_select_organizer` and `public.moderate_item` (0008 §3) both gate on
 *    the ITEM's `revealed_at`, with a comment saying why, and
 *    `t_item_reveal_late_approval` (0004) delivers each late approval the
 *    instant it is approved.
 *
 *    This route used to throw that away. It computed `revealed` from
 *    `collection.state`, returned `decidable: false`, stopped requesting bodies
 *    and failed every moderate action with 409 — so at 09:00 every message still
 *    pending became permanently unreadable and un-approvable by the only person
 *    authorised to approve it, while the schedule screen's "whatever you have
 *    not read by then simply will not be included" quietly meant NEVER. At 30-60
 *    relatives in three scripts that is a dozen messages destroyed by a UI
 *    guard, which is the class of failure TECH.md §5.1 calls the worst this
 *    product has.
 *
 *    So: the database decides what comes back (a revealed item is not in the
 *    list — see `listMessages`), and each card is decidable if and only if that
 *    item has not revealed. A revealed message is read-only and says so. The
 *    rule itself lives in `_server/review-authority.ts` so that it is asserted
 *    rather than only described; `review-authority.test.mts` is the guard, and
 *    it checks this file too, because this file is where the bug lived.
 *
 *    The item must still be one of THIS page's messages before anything is
 *    decided. `moderate_item` authorises against the item's own collection, not
 *    against the one named in the URL, and rejection of a revealed item would
 *    route to `app.remove_item` — a permanent delete out of the recipient's
 *    vault. The list the check runs against comes from the database under RLS, so
 *    it closes the cross-collection path and the stale-form path together.
 *
 * 2. INCOMPLETE MODERATION NEVER BLOCKS THE REVEAL, AND IS NOT A LOSS.
 *    TECH.md §7.1 rule 4: "An organizer who stops three messages short the night
 *    before is the likeliest real-world failure. Reveal what is approved, notify
 *    the organizer about the remainder, and let the birthday happen."
 *    `app.execute_reveal()` does exactly that, so nothing here forces the queue
 *    empty and nothing here nags. What this screen owes the organizer is the
 *    truth about what is left: it missed the first moment, and reading it now
 *    still sends it.
 *
 * 3. A DECISION IS A GUARDED TRANSITION, NOT AN ACTION. `moderate_item` is
 *    idempotent, so a double tap, a resubmitted form or a retried request is a
 *    no-op that succeeds.
 *
 * 4. NO MESSAGE CONTENT IN LOGS, EVER (TECH.md §6). The bodies pass through
 *    this file on every load and are never logged, never put in a query string
 *    and never echoed into an error.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	const collection = await getCollection(context, event.params.collectionId);

	/*
	 * Bodies are requested whatever the collection's state, because the rows that
	 * come back are the ones the organizer may still decide on. The recipient's
	 * own messages are withheld by RLS one layer down, which is the only place
	 * that can be enforced anyway.
	 */
	return {
		messages: await listMessages(context, event.params.collectionId, true),
		/**
		 * The day has come and gone. The organizer's remaining work is real but it
		 * is no longer "before the day", and the copy says so.
		 */
		dayHasCome: collection?.state === 'revealed'
	};
};

export const actions: Actions = {
	moderate: async (event) => {
		const { context } = await requireOrganizer(event);
		const collectionId = event.params.collectionId!;

		const collection = await getCollection(context, collectionId);
		if (!collection) return fail(404, { problem: 'gone' as const });

		const form = await event.request.formData();
		const itemId = String(form.get('itemId') ?? '');
		const decision = String(form.get('decision') ?? '');

		if (!itemId || !['approved', 'rejected', 'pending'].includes(decision)) {
			return fail(400, { problem: 'refused' as const });
		}

		/*
		 * The item must be one of this collection's, and one this organizer may
		 * still decide on. Both questions are `reviewAuthority`'s, and the answer
		 * turns on the ITEM's reveal and never on the collection's state — see
		 * that file for the failure this separation exists to prevent, and
		 * `_server/review-authority.test.mts` for the guard on it.
		 *
		 * The list comes from the database under RLS, which already excludes
		 * anything revealed (0008 §3), so membership here is the whole check.
		 * Bodies are not requested for it.
		 */
		const ours = await listMessages(context, collectionId, false);
		const verdict = reviewAuthority(ours, itemId, collection.state);
		if (!verdict.decide) return fail(verdict.status, { problem: verdict.problem });

		try {
			await moderateItem(context, itemId, decision as 'approved' | 'rejected' | 'pending');
		} catch (error) {
			if (error instanceof RestError) {
				// Ids and outcomes. Never the decision's subject matter.
				log('warn', 'organizer_moderation_refused', { status: error.status });
				return fail(400, { problem: 'refused' as const });
			}
			throw error;
		}

		log('info', 'organizer_moderated', { decision });
		return { decided: true };
	},

	/**
	 * Close the collection to new messages. `collecting → moderating` is one of
	 * the transitions `set_collection_state` allows, and it is reversible —
	 * `moderating → collecting` is allowed too, because someone always turns up
	 * late and a one-way door here would cost a real message.
	 */
	close: async (event) => {
		const { context } = await requireOrganizer(event);
		try {
			await setCollectionState(context, event.params.collectionId!, 'moderating');
		} catch (error) {
			if (error instanceof RestError) return fail(400, { problem: 'refused' as const });
			throw error;
		}
		return { closed: true };
	},

	reopen: async (event) => {
		const { context } = await requireOrganizer(event);
		try {
			await setCollectionState(context, event.params.collectionId!, 'collecting');
		} catch (error) {
			if (error instanceof RestError) return fail(400, { problem: 'refused' as const });
			throw error;
		}
		return { reopened: true };
	}
};
