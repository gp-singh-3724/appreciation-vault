import { fail, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../../_server/guard';
import { listLinks, listMessages, mintLink, RestError } from '../../../../_server/data';
import { attribution } from '../../../../_server/attribution';
import { log } from '$lib/log';

/**
 * "See who has written, nudge who has not" (STRATEGY.md §4).
 *
 * Said entirely in names and sentences. DESIGN.md §13 forbids counters and
 * badges, and this is the screen where the pull toward "7 / 12" is strongest —
 * so the load hands the template names, and the one integer it does hand over
 * (how many contributors the database will not name) goes straight into a word
 * helper. There is no ratio, no chip and no progress bar on this surface.
 *
 * Bodies are not loaded. Who wrote is a different question from what they
 * wrote, and only /review asks the second one.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	const [messages, links] = await Promise.all([
		listMessages(context, event.params.collectionId, false),
		listLinks(context, event.params.collectionId)
	]);

	/*
	 * Each name once (`_server/attribution.ts`). The names are the whole of this
	 * screen and the database mints a person row per submission (0008 §2), so
	 * without this an aunt who wrote twice appears twice — in the sentence AND
	 * against the organizer's own roster.
	 */
	const wrote = attribution(messages);

	return {
		authorNames: wrote.names,
		anonymousCount: wrote.unnamed,
		hasLiveLink: links.some((link) => link.revokedAt === null)
	};
};

export const actions: Actions = {
	/**
	 * A nudge is a fresh link plus a short message the organizer sends
	 * themselves. It is NOT a notification this product sends on their behalf,
	 * and it carries no countdown: DESIGN.md §13 rules out "fake deadline
	 * urgency on collections" and there is no re-engagement machinery anywhere
	 * in this product.
	 *
	 * It mints rather than reuses because the old secret is unrecoverable by
	 * construction — only its sha256 was ever stored (TECH.md §6). Old links go
	 * on working, so an extra one costs nothing and gains per-link revocation.
	 */
	nudge: async (event) => {
		const { context } = await requireOrganizer(event);
		try {
			const minted = await mintLink(context, event.params.collectionId!);
			log('info', 'organizer_nudge_link_minted', { collection_present: true });
			return { secret: minted.secret };
		} catch (error) {
			if (error instanceof RestError) {
				log('warn', 'organizer_nudge_refused', { status: error.status });
				return fail(400, { problem: 'refused' as const });
			}
			throw error;
		}
	}
};
