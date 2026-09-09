import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { listMessages } from '../../../_server/data';
import { countUndecided } from '$lib/components/organizer/moderation';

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
