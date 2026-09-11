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
import { countUndecided } from '$lib/components/organizer/moderation';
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
	const [messages, recipientLinks, claim] = await Promise.all([
		listMessages(context, collectionId, false),
		listRecipientLinks(context, collectionId),
		readClaimStatusOrUnknown(context, collectionId)
	]);

	return {
		authorNames: messages
			.map((message) => message.authorName)
			.filter((name): name is string => name !== null),
		anonymousCount: messages.filter((message) => message.authorName === null).length,
		// `auto_held` counts as waiting: the database's own outstanding-moderation
		// predicate is `in ('pending','auto_held')`, and only `approved` reveals.
		pendingCount: countUndecided(messages),
		approvedCount: messages.filter((message) => message.moderationState === 'approved').length,
		/** Live reveal links, newest first. Metadata only — the secret was shown once. */
		liveRecipientLinks: recipientLinks.filter((link) => link.revokedAt === null),
		claim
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
	 * The organizer's answer to a link that went to the wrong person before the
	 * recipient claimed. Every live reveal link for the collection is revoked,
	 * not just the newest: minting another (`create_recipient_link`, 0010 §5)
	 * does not retire the earlier ones, and an old link is exactly as much
	 * claim authority as a new one until someone signs in with it. The set is
	 * read here, server-side, so a stale page cannot leave one standing. After
	 * this none of them opens the reveal or claims; a new one is minted above.
	 * It does NOT undo a claim that has already happened — that is a support
	 * conversation with an audit trail (`recovery_event`), never a button.
	 */
	revokeRecipientLink: async (event) => {
		const { context } = await requireOrganizer(event);
		const collectionId = event.params.collectionId!;

		const live = (await listRecipientLinks(context, collectionId)).filter(
			(link) => link.revokedAt === null
		);
		if (live.length === 0) return fail(400, { problem: 'refused' as const });

		try {
			for (const link of live) {
				await revokeRecipientLink(context, link.id);
			}
		} catch (error) {
			if (!(error instanceof RestError)) throw error;
			return fail(400, { problem: 'refused' as const });
		}
		log('info', 'recipient_links_revoked', { collection_id: collectionId, count: live.length });
		return { recipientLinkRevoked: true, revokedCount: live.length };
	}
};
