/**
 * The worked examples. PROMPTS.md §4.1 — "The strongest lever is not a rule."
 *
 *   "Show a real worked example beside the field, for the anchor they picked.
 *    Modelling beats instruction, and with AI off the table it is the best tool
 *    available."
 *
 * There is no AI in this flow (FEATURES.md §1.2), so this is not a fallback for
 * a missing feature — it *is* the feature. It is the single strongest thing on
 * the screen for getting a fact instead of an adjective, which is why it is
 * shown for every anchor that has one rather than hidden behind a disclosure.
 *
 * The English strings are PROMPTS.md §2 verbatim, with typographic quotes.
 * They will be replaced by real Stage 0 corpus messages — anonymised, with
 * permission — which is the concrete reason STRATEGY.md §6 requires keeping
 * every collected message tagged with the prompt that produced it.
 *
 * `other` HAS NO EXAMPLE, DELIBERATELY. PROMPTS.md §2.6: it is "an escape
 * hatch, not an option — a blank pair of boxes is what the other five exist to
 * avoid." Modelling it would make it look like a sixth equal choice.
 */

import { m } from '$lib/paraglide/messages.js';
import type { PromptId } from '$lib/prompts';

export const WORKED_EXAMPLE: Readonly<Record<PromptId, (() => string) | null>> = {
	showed_up: () => m.example_showed_up(),
	unnoticed_strength: () => m.example_unnoticed_strength(),
	moment: () => m.example_moment(),
	said: () => m.example_said(),
	counterfactual: () => m.example_counterfactual(),
	other: null
};

export function workedExample(id: PromptId): string | null {
	const fn = WORKED_EXAMPLE[id];
	return fn ? fn() : null;
}
