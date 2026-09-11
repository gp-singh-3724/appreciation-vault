import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import {
	getCollection,
	listMessages,
	listRecipientLinks,
	mintRecipientLink,
	readClaimStatus,
	revokeRecipientLink,
	RestError,
	type ClaimStatus
} from '../../../_server/data';
import { attribution } from '../../../_server/attribution';
import { isRevealDayIn, localMomentHasPassed } from '../../../_server/zones';
import { countUndecided } from '$lib/components/organizer/moderation';
import {
	decideRevoke,
	REVOKE_CONFIRM_FIELD,
	REVOKE_CONFIRM_VALUE
} from '$lib/recipient';
import { log } from '$lib/log';

/**
 * The collection, at a glance — in sentences.
 *
 * Bodies are deliberately NOT loaded here. This screen has no reason to hold a
 * stranger's message about their dead mother in an SSR payload; reading them is
 * what /review is for, and it asks for them explicitly.
 *
 * ── "Claimed by …" ──────────────────────────────────────────────────────────
 *
 * Also loaded here: whether the recipient has bound an account, and to which
 * mailbox (`collection_claim_status`, 0010 §7). This is the visible half of
 * the trust model. Before the first claim, the reveal link IS claim authority
 * — there is nothing else a person who has never touched the product could
 * hold — so a link that went to the wrong person could be claimed by the wrong
 * person. Nothing in the database can tell right from wrong there; the
 * organizer can, because they know who the recipient is. So the mailbox is
 * shown to them, here, on a no-store page, and never copied into a row or a
 * log. The other half is the revoke below.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	const collectionId = event.params.collectionId;
	const [collection, messages, recipientLinks, claim] = await Promise.all([
		getCollection(context, collectionId),
		listMessages(context, collectionId, false),
		listRecipientLinks(context, collectionId),
		readClaimStatusOrUnknown(context, collectionId)
	]);

	/*
	 * Who wrote, each name once (`_server/attribution.ts`): the database now
	 * discloses the contributor's name to the organizer (0011 §1), and
	 * submit_contribution mints a person row per submission on purpose, so one
	 * aunt writing twice would otherwise read "Priya, Priya and Arjun".
	 */
	const wrote = attribution(messages);

	/*
	 * REVEAL DAY, IN THE RECIPIENT'S ZONE — not in the organizer's. The clock
	 * unlocks the messages and nothing reaches the recipient until the organizer
	 * sends them the link, so this screen has to say so ON THE DAY, unprompted;
	 * 09:00 Asia/Kolkata is 03:30 in London and an organizer cannot be asked to
	 * remember something while asleep. Computed server-side so the first painted
	 * frame is already right.
	 */
	const today = collection
		? isRevealDayIn(collection.revealLocalDate, collection.revealTimezone)
		: false;
	const momentPassed = collection
		? localMomentHasPassed(
				collection.revealLocalDate,
				collection.revealLocalTime,
				collection.revealTimezone
			)
		: false;

	return {
		authorNames: wrote.names,
		anonymousCount: wrote.unnamed,
		// `auto_held` counts as waiting: the database's own outstanding-moderation
		// predicate is `in ('pending','auto_held')`, and only `approved` reveals.
		pendingCount: countUndecided(messages),
		approvedCount: messages.filter((message) => message.moderationState === 'approved').length,
		/** Live reveal links, newest first. Metadata only — the secret was shown once. */
		liveRecipientLinks: recipientLinks.filter((link) => link.revokedAt === null),
		claim,
		/** Is it the day, where they are, and has the moment itself gone by? */
		revealDay: { today, momentPassed }
	};
};

/**
 * `null` is "could not tell", and the page then says nothing about the claim
 * rather than guessing in either direction. The rest of the screen is worth
 * more than this one sentence, so a failure here is logged and survived.
 */
async function readClaimStatusOrUnknown(
	context: Parameters<typeof readClaimStatus>[0],
	collectionId: string
): Promise<ClaimStatus | null> {
	try {
		return await readClaimStatus(context, collectionId);
	} catch (error) {
		if (!(error instanceof RestError)) throw error;
		// Already logged with a status and a code by rest.ts, and never with a body.
		return null;
	}
}

export const actions: Actions = {
	/**
	 * The link the RECIPIENT opens — on the web, which is how an iPhone
	 * recipient gets the reveal at all (TECH.md §4), and the proof of possession
	 * they present to bring the vault into the app (0010). It is a hash-stored
	 * secret (`create_recipient_link`), returned exactly once; it carries no name
	 * and no message, and it resolves to nothing until the clock has revealed the
	 * collection (`app.execute_reveal`, 0004). So the organizer can prepare the
	 * WhatsApp message the night before and send it on the day: opening it early
	 * shows "not valid", and stamps nothing.
	 *
	 * Minted only by an explicit POST, never on a GET, for the same reason the
	 * share link is: a hover-preload must not mint anything.
	 */
	recipientLink: async (event) => {
		const { context } = await requireOrganizer(event);
		const collectionId = event.params.collectionId!;

		const collection = await getCollection(context, collectionId);
		if (!collection) return fail(404, { problem: 'gone' as const });
		if (collection.state !== 'scheduled' && collection.state !== 'revealed') {
			// Nothing to open yet. The schedule page is where this becomes real.
			return fail(409, { problem: 'not_scheduled' as const });
		}

		let minted;
		try {
			minted = await mintRecipientLink(context, collectionId);
		} catch (error) {
			if (!(error instanceof RestError)) throw error;
			log('warn', 'recipient_link_mint_refused', { status: error.status });
			return fail(400, { problem: 'refused' as const });
		}

		// Ids only. Never the secret, never the name.
		log('info', 'recipient_link_minted', { collection_id: collection.id });
		return { recipientLink: `${event.url.origin}/r/${minted.secret}` };
	},

	/**
	 * The organizer's answer to a link that went to the wrong person. Every live
	 * reveal link for the collection is revoked, not just the newest: minting
	 * another (`create_recipient_link`, 0010 §5) does not retire the earlier
	 * ones, and an old link is exactly as much claim authority as a new one
	 * until someone signs in with it. The set is read here, server-side, so a
	 * stale page cannot leave one standing. After this none of them opens the
	 * reveal or claims; a new one is minted above. It does NOT undo a claim that
	 * has already happened — that is a support conversation with an audit trail
	 * (`recovery_event`), never a button.
	 *
	 * ── ONCE THE RECIPIENT HAS CLAIMED, THIS IS NOT A CASUAL POST ──
	 *
	 * `/v/<vaultToken>` is minted from the `/r/<secret>` resolution, so revoking
	 * after a claim takes an iPhone recipient's only reader away from her. The
	 * page used to protect that by HIDING the button, which protects nothing: an
	 * action is reachable whether or not its button rendered, and hiding it also
	 * removed the one escape hatch the wrong-claim case needs. `decideRevoke`
	 * (`$lib/recipient.ts`) holds both halves of that rule, and the
	 * claim is read HERE rather than trusted from the form.
	 *
	 * `public.revoke_recipient_link` itself still has no claimed-guard — it
	 * checks `app.organizes_collection` and nothing else (0010:663). That guard
	 * belongs in SQL too, as an explicit second argument defaulting to false, so
	 * that this check is defence in depth rather than the only one.
	 */
	revokeRecipientLink: async (event) => {
		const { context } = await requireOrganizer(event);
		const collectionId = event.params.collectionId!;

		const form = await event.request.formData();
		const confirmed = form.get(REVOKE_CONFIRM_FIELD) === REVOKE_CONFIRM_VALUE;

		const [live, claim] = await Promise.all([
			listRecipientLinks(context, collectionId).then((links) =>
				links.filter((link) => link.revokedAt === null)
			),
			readClaimStatusOrUnknown(context, collectionId)
		]);

		const decision = decideRevoke({
			liveCount: live.length,
			// `null` is "could not tell", and it counts as claimed.
			claimed: claim === null ? null : claim.claimed,
			confirmed
		});
		if (decision === 'nothing_live') return fail(400, { problem: 'refused' as const });
		if (decision === 'confirm_claimed') {
			// Not an error: the organizer is told what stopping the link now does
			// and asked again. Nothing is logged — a refused POST carries nothing
			// worth recording, and this one may be a double submit.
			//
			// THE FRESH CLAIM TRAVELS WITH THE REFUSAL. `use:enhance` re-runs the
			// load only for `result.type === 'success'` (kit's forms.js), so on a
			// 409 the page still holds the claim state it was rendered with — and
			// the stale page is EXACTLY the case this guard exists for: drawn
			// before the claim, tapped after it. Reading the refusal's own answer
			// instead of `data.claim` is what lets the screen say anything at all,
			// and lets the organizer confirm rather than tap a button that can
			// only refuse again. `null` stays "could not tell".
			return fail(409, {
				problem: 'claimed_confirm' as const,
				claimedNow: claim === null ? null : claim.claimed
			});
		}

		try {
			for (const link of live) {
				await revokeRecipientLink(context, link.id);
			}
		} catch (error) {
			if (!(error instanceof RestError)) throw error;
			return fail(400, { problem: 'refused' as const });
		}
		log('info', 'recipient_links_revoked', {
			collection_id: collectionId,
			count: live.length,
			after_claim: claim?.claimed === true
		});
		return { recipientLinkRevoked: true, revokedCount: live.length };
	}
};
