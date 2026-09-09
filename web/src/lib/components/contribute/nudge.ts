/**
 * The specificity nudge. PROMPTS.md §4.
 *
 * ────────────────────────────────────────────────────────────────────────────
 * THE ONE RULE THIS FILE EXISTS TO PROTECT
 *
 *   "Both are nudges. Neither blocks submission, ever."
 *   "A generic message is worth more than no message."
 *
 * So this module returns a *question to show*, and nothing else. It exports no
 * validator, no `isSpecific`, no score, no boolean that a caller could hang a
 * disabled submit button off by accident. Whether the form can be submitted is
 * decided in `draft.ts` by `canSubmit()`, which does not import this file and
 * never will. That separation is the safety mechanism — see `nudge.test.ts`.
 * ────────────────────────────────────────────────────────────────────────────
 *
 * There is no AI in this flow (FEATURES.md §1.2), so the check has to be
 * something a regex can do. PROMPTS.md §4 gives exactly two rules:
 *
 *   1. Field 1 under about eight words  → "Can you say where you were, or
 *      roughly when this was?"
 *   2. The whole message matches only a small trait-word list with nothing
 *      else → "What is one time you saw that?"
 *
 * NO IMPORTS ON PURPOSE. This module is plain, dependency-free TypeScript so
 * that `node --test` can load it directly (see nudge.test.ts) without a Vite,
 * Svelte or Paraglide toolchain in the path. The nudge is the part of the
 * contributor flow most likely to be quietly broken by a refactor, so it must
 * stay the part that is cheapest to test.
 */

/** Which nudge to show. The caller maps this to a Paraglide message. */
export type NudgeId = 'more_detail' | 'one_time';

/**
 * PROMPTS.md §4 rule 1: "under about eight words". Deliberately *about* — the
 * doc is explicit that "Length is a weak signal — do not lean on it", and that
 * "the word count only ever triggers a question, never a judgement."
 */
export const NUDGE_MIN_WORDS = 8;

/**
 * PROMPTS.md §4 rule 2, verbatim: kind, sweet, amazing, best, wonderful,
 * special, caring, lovely.
 *
 * DRAFTED, NOT VERBATIM, FOR HINDI. PROMPTS.md §6 supplies Hindi for the five
 * anchors only; this list has no counterpart there, so the Devanagari entries
 * below are a first pass and need the same native check §3 requires of the
 * anchors. Getting them wrong is cheap in the right direction: a missed trait
 * word means a nudge that does not appear, never a message that cannot be sent.
 */
export const TRAIT_WORDS: Readonly<Record<string, readonly string[]>> = {
	en: ['kind', 'sweet', 'amazing', 'best', 'wonderful', 'special', 'caring', 'lovely'],
	hi: ['अच्छी', 'अच्छे', 'अच्छा', 'प्यारी', 'प्यारे', 'प्यारा', 'बहुत', 'ख़ास', 'खास', 'शानदार']
};

/**
 * Words that carry no event by themselves. Removing them is what makes rule 2's
 * "with nothing else" mean anything: *"she is so kind and caring"* is trait-only
 * once the scaffolding is stripped, but *"she's a good listener"* is not,
 * because `listener` survives.
 *
 * Kept small on purpose. Every word added here makes the trait-only nudge fire
 * more often, and a nudge that fires on a real message is worse than one that
 * misses — it is the one moment in this flow where the product talks back to
 * someone who has just written something true.
 */
const FILLER: Readonly<Record<string, readonly string[]>> = {
	en: [
		'a', 'an', 'the', 'and', 'or', 'but', 'so', 'very', 'really', 'such', 'too', 'most',
		'i', 'me', 'my', 'im', 'you', 'your', 'she', 'her', 'he', 'him', 'his', 'they', 'them',
		'their', 'it', 'its', 'we', 'us', 'our',
		'is', 'are', 'was', 'were', 'be', 'been', 'being', 'am', 's', 'has', 'have', 'had',
		'that', 'this', 'just', 'always', 'never', 'to', 'of', 'in', 'on', 'at', 'for', 'with'
	],
	hi: [
		'और', 'या', 'है', 'हैं', 'था', 'थी', 'थे', 'हो', 'को', 'का', 'की', 'के', 'में', 'से',
		'पर', 'ही', 'भी', 'यह', 'वह', 'वे', 'आप', 'मैं', 'मुझे', 'मेरा', 'मेरी', 'मेरे',
		'उन्हें', 'उनका', 'उनकी', 'उनके', 'बस', 'तो', 'एक'
	]
};

/**
 * Unicode-aware word split.
 *
 * `\p{M}` IS LOAD-BEARING, not defensive. Devanagari matras (ि ा ी े ो), the
 * virama and the anusvara are all in the Mark category, not Letter — so the
 * obvious `[\p{L}\p{N}]+` cuts "दिया" into three tokens and reports a five-word
 * Hindi sentence as eight words. That would fire the length nudge on messages
 * that do not deserve it, in one language and not the other, and it would never
 * show up in an English-only test. U+200C/U+200D are word-internal in Devanagari
 * conjuncts and are kept for the same reason.
 */
function tokenise(text: string): string[] {
	return (text.toLocaleLowerCase().match(/[\p{L}\p{N}\p{M}\u200C\u200D]+/gu) ?? []).filter(
		(t) => t.length > 0
	);
}

/** Exported because the field-1 rule is the one people most often re-derive wrongly. */
export function countWords(text: string): number {
	return tokenise(text).length;
}

function listFor(table: Readonly<Record<string, readonly string[]>>, locale: string): Set<string> {
	// `hi-IN` and `hi` are the same list. Fall back to `en` for a locale we have
	// no list for, rather than to nothing: an empty list would silently disable
	// rule 2 for every language we have not got to yet.
	const base = locale.split('-')[0];
	return new Set(table[base] ?? table.en ?? []);
}

export interface NudgeInput {
	readonly whatHappened: string;
	readonly whyItMattered: string;
	/** BCP-47. Drives which trait/filler lists apply. */
	readonly locale: string;
}

/**
 * Returns which nudge to show, or `null` for none.
 *
 * ORDER: rule 2 is evaluated first, even though PROMPTS.md numbers it second.
 * A trait-only message is always also a short one, so both rules match it and
 * only one question can be asked. "What is one time you saw that?" is the
 * better question there, because the problem is not that the message is short —
 * "You said 'just come.' So I came." is eleven words and is one of the best
 * examples in the document — the problem is that it contains no event.
 */
export function nudgeFor(input: NudgeInput): NudgeId | null {
	const whole = `${input.whatHappened} ${input.whyItMattered}`;
	const tokens = tokenise(whole);

	// Nothing written yet is not a failure to be specific. Say nothing.
	if (tokens.length === 0) return null;

	const traits = listFor(TRAIT_WORDS, input.locale);
	const filler = listFor(FILLER, input.locale);

	const substantive = tokens.filter((t) => !filler.has(t));
	const traitsPresent = substantive.some((t) => traits.has(t));
	const onlyTraits = traitsPresent && substantive.every((t) => traits.has(t));

	if (onlyTraits) return 'one_time';
	if (countWords(input.whatHappened) < NUDGE_MIN_WORDS) return 'more_detail';
	return null;
}
