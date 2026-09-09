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
 * 1. ACCESS ENDS AT REVEAL. Once the collection has revealed, the messages
 *    belong to the recipient. The bodies are then not requested from the
 *    database at all — not fetched and hidden in the template, which would
 *    leave them sitting in the SSR payload — and the decide actions refuse.
 *    (The database itself still permits an organizer SELECT on items in their
 *    own collection for ever: `item_select_organizer` in 0002 carries no reveal
 *    condition. Narrowing that is a database change; this is the product rule,
 *    enforced where this area owns it.)
 *
 *    That guard is only real if it is applied to the collection the ITEM is in.
 *    `moderate_item` authorises against the item's own collection, not against
 *    the one named in the URL, so checking `params.collectionId` alone would let
 *    a revealed item be posted to an unrevealed collection's action and
 *    destroyed — rejection after reveal routes to `app.remove_item`, which is
 *    permanent. So the action confirms the item is one of THIS page's messages
 *    before it decides anything. That single condition closes the
 *    cross-collection path and the stale-form path together.
 *
 * 2. INCOMPLETE MODERATION NEVER BLOCKS THE REVEAL. TECH.md §7.1 rule 4:
 *    "An organizer who stops three messages short the night before is the
 *    likeliest real-world failure. Reveal what is approved, notify the
 *    organizer about the remainder, and let the birthday happen."
 *    `app.execute_reveal()` already does exactly that, so nothing here has to
 *    force the queue empty — and nothing here nags about it either.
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
	const revealed = collection?.state === 'revealed';

	return {
		messages: await listMessages(context, event.params.collectionId, !revealed),
		decidable: !revealed
	};
};

export const actions: Actions = {
	moderate: async (event) => {
		const { context } = await requireOrganizer(event);
		const collectionId = event.params.collectionId!;

		const collection = await getCollection(context, collectionId);
		if (!collection) return fail(404, { problem: 'gone' as const });
		if (collection.state === 'revealed') {
			// Not an error the organizer did anything wrong to cause — the moment
			// simply passed while they had the page open.
			return fail(409, { problem: 'already_revealed' as const });
		}

		const form = await event.request.formData();
		const itemId = String(form.get('itemId') ?? '');
		const decision = String(form.get('decision') ?? '');

		if (!itemId || !['approved', 'rejected', 'pending'].includes(decision)) {
			return fail(400, { problem: 'refused' as const });
		}

		/*
		 * The item must be one of this collection's. Without this the reveal guard
		 * above is checking the wrong collection's state: `moderate_item`
		 * authorises against the item's own collection, so an itemId from a
		 * REVEALED collection posted here would be accepted and — because
		 * rejection after reveal routes to `app.remove_item` — permanently
		 * destroyed. Bodies are not requested for this check.
		 */
		const ours = await listMessages(context, collectionId, false);
		if (!ours.some((message) => message.id === itemId)) {
			return fail(400, { problem: 'refused' as const });
		}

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
