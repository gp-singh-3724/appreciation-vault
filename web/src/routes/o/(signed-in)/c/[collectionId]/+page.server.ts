import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { getCollection, listMessages } from '../../../_server/data';
import { countUndecided } from '$lib/components/organizer/moderation';
import { log } from '$lib/log';
import { ConfigError, serverConfig } from '$lib/server/env';
import { mintRecipientToken } from '$lib/server/reveal/token';

/**
 * The collection, at a glance — in sentences.
 *
 * Bodies are deliberately NOT loaded here. This screen has no reason to hold a
 * stranger's message about their dead mother in an SSR payload; reading them is
 * what /review is for, and it asks for them explicitly.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	const messages = await listMessages(context, event.params.collectionId, false);

	return {
		authorNames: messages
			.map((message) => message.authorName)
			.filter((name): name is string => name !== null),
		anonymousCount: messages.filter((message) => message.authorName === null).length,
		// `auto_held` counts as waiting: the database's own outstanding-moderation
		// predicate is `in ('pending','auto_held')`, and only `approved` reveals.
		pendingCount: countUndecided(messages),
		approvedCount: messages.filter((message) => message.moderationState === 'approved').length
	};
};

export const actions: Actions = {
	/**
	 * The link the RECIPIENT opens — on the web, which is how an iPhone
	 * recipient gets the reveal at all (TECH.md §4). It is a signed capability
	 * bound to this collection, its recipient and their vault
	 * (`$lib/server/reveal/token.ts`); it carries no name and no message, and it
	 * resolves to nothing until the clock has revealed the collection
	 * (`app.execute_reveal`, 0004). So the organizer can prepare the WhatsApp
	 * message the night before and send it on the day: opening it early shows
	 * "not valid", and stamps nothing.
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

		let sessionKey: Uint8Array;
		try {
			sessionKey = serverConfig(event.platform).sessionKey;
		} catch (error) {
			if (error instanceof ConfigError) {
				log('error', 'recipient_link_unconfigured', { name: error.name });
				return fail(503, { problem: 'unconfigured' as const });
			}
			throw error;
		}

		const token = await mintRecipientToken(sessionKey, {
			kind: 'reveal',
			collectionId: collection.id,
			vaultId: collection.recipientVaultId,
			personId: collection.recipientPersonId
		});

		// Ids only. Never the token, never the name.
		log('info', 'recipient_link_minted', { collection_id: collection.id });
		return { recipientLink: `${event.url.origin}/r/${token}` };
	}
};
