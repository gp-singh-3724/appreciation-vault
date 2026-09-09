/**
 * The database's prompt ids and the web app's anchor ids are not the same
 * strings, and both are load-bearing.
 *
 *   supabase/migrations/0001_schema.sql  'anchor.showed_up', 'anchor.good_at',
 *                                        'anchor.moment', 'anchor.said',
 *                                        'anchor.gone_worse',
 *                                        'anchor.something_else'
 *   web/src/lib/prompts.ts               'showed_up', 'unnoticed_strength',
 *                                        'moment', 'said', 'counterfactual',
 *                                        'other'
 *
 * `item.prompt_id` is a foreign key to `public.prompt`, so the database's
 * spelling is the one that is stored, and FEATURES.md §3.1 calls it "the
 * highest-leverage thing you will ever learn about this product". The two
 * vocabularies should be reconciled — that is a change to the prompt catalogue
 * or to the migration, and both belong to other areas — so until then this is
 * the single translation table, in one file, rather than a string literal
 * scattered through templates.
 *
 * PROMPTS.md §5: the title always renders with the recipient's REAL NAME, never
 * a pronoun. That is why this returns a function of the name rather than a
 * string.
 */
import { PROMPT_ANCHORS, type PromptAnchor } from '$lib/prompts';

const BY_DATABASE_ID: Record<string, string> = {
	'anchor.showed_up': 'showed_up',
	'anchor.good_at': 'unnoticed_strength',
	'anchor.moment': 'moment',
	'anchor.said': 'said',
	'anchor.gone_worse': 'counterfactual',
	'anchor.something_else': 'other'
};

export function anchorFor(databasePromptId: string): PromptAnchor | undefined {
	const webId = BY_DATABASE_ID[databasePromptId] ?? databasePromptId;
	return PROMPT_ANCHORS.find((anchor) => anchor.id === webId);
}

/** The anchor this message was written against, named with the recipient. */
export function promptTitle(databasePromptId: string, recipientName: string): string {
	return anchorFor(databasePromptId)?.title(recipientName) ?? 'Something else';
}

/** The two field labels, so a message reads back in the shape it was written in. */
export function promptFieldLabels(
	databasePromptId: string,
	recipientName: string
): { whatHappened: string; whyItMattered: string } {
	const anchor = anchorFor(databasePromptId);
	if (!anchor) return { whatHappened: 'What happened', whyItMattered: 'Why it mattered' };
	return {
		whatHappened: anchor.fields[0].label(recipientName),
		whyItMattered: anchor.fields[1].label(recipientName)
	};
}
