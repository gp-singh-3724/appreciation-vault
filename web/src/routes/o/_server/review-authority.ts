/**
 * WHO MAY STILL BE DECIDED ON — the one rule the moderation screen must not get
 * wrong, extracted so it can be asserted rather than merely commented.
 *
 * THE BUG THIS EXISTS TO PREVENT, WHICH HAS ALREADY HAPPENED ONCE.
 *
 * 0008 §3 deliberately ends the organizer's authority at the ITEM's
 * `revealed_at`, never at the collection's state, and says so in a comment;
 * `t_item_reveal_late_approval` (0004) delivers each late approval the instant
 * it is made. The review route used to gate on `collection.state === 'revealed'`
 * instead: it stopped requesting bodies, marked every card undecidable, and
 * failed every moderate action with 409. So at 09:00 every message still pending
 * became permanently unreadable and un-approvable by the only person authorised
 * to approve it — the schedule screen's "whatever you have not read by then
 * simply will not be included" quietly meaning NEVER. At 30-60 relatives in
 * three scripts that is a dozen messages destroyed by a UI guard, which TECH.md
 * §5.1 calls the worst class of failure this product has. The database was never
 * the broken half and a database test could not have caught it.
 *
 * So the rule, in one place, in one function:
 *
 *   A MESSAGE IS THE ORGANIZER'S TO DECIDE IF AND ONLY IF THAT MESSAGE HAS NOT
 *   REVEALED. The collection's state is not consulted, and cannot be: it is not
 *   a parameter of the decision at all.
 *
 * The collection's state IS still passed in, and reaches exactly one thing — the
 * wording of a REFUSAL that has already been decided on other grounds. A stale
 * tab whose message revealed while it sat open deserves a true sentence rather
 * than "that did not go through". That is copy, not authority, and keeping it
 * here is what stops it drifting back into being authority.
 *
 * MEMBERSHIP IS PART OF THE RULE. The list handed in comes from the database
 * under RLS (`item_select_organizer`: `collection_id is not null and revealed_at
 * is null and app.organizes_collection(collection_id)`), so an item id from
 * another collection is simply not in it. That matters: `moderate_item`
 * authorises against the item's OWN collection rather than the one in the URL,
 * and rejecting a revealed item routes to `app.remove_item` — a permanent delete
 * out of the recipient's vault. Membership and reveal are therefore checked
 * together, here, and a caller that has both cannot skip one.
 *
 * Nothing in this file touches a message body (TECH.md §6).
 */

/** As much of a message as the rule needs. Deliberately not the body. */
export interface ReviewableMessage {
	readonly id: string;
	readonly revealed: boolean;
}

export type ReviewAuthority =
	| { readonly decide: true }
	| { readonly decide: false; readonly status: 400; readonly problem: 'refused' }
	| { readonly decide: false; readonly status: 409; readonly problem: 'already_revealed' };

/**
 * @param messages   this collection's messages, as the database returned them.
 * @param itemId     the id the form posted.
 * @param collectionState  used ONLY to choose the wording of a refusal.
 */
export function reviewAuthority(
	messages: readonly ReviewableMessage[],
	itemId: string,
	collectionState: string
): ReviewAuthority {
	const mine = messages.find((message) => message.id === itemId);

	// The whole of the authority rule. The day having come is not in it.
	if (mine && !mine.revealed) return { decide: true };

	/*
	 * Refused — now the wording. An id from another collection lands here too and
	 * gets the same answer, having been told nothing it did not already know
	 * about its OWN collection.
	 */
	if (collectionState === 'revealed') {
		return { decide: false, status: 409, problem: 'already_revealed' };
	}
	return { decide: false, status: 400, problem: 'refused' };
}
