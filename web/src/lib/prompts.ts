/**
 * The five prompt anchors, plus the escape hatch. PROMPTS.md §2.
 *
 * "Everything about whether this product works runs through these five strings"
 * (PROMPTS.md, header). There is no AI in this flow (FEATURES.md §1.2), so the
 * prompts, the field labels and the worked examples are the entire mechanism.
 *
 * Three things this file encodes that are easy to lose later:
 *
 * 1. ORDER IS A LEVER (PROMPTS.md §7). The first anchor gets picked
 *    disproportionately, so `showed_up` is first because it is the highest-yield
 *    one. `other` is always present, always last, and never the default (§2.6).
 *
 * 2. THE FIELDS ARE INVERTED ON `unnoticed_strength` ON PURPOSE (§2.2). It is
 *    the one trait-shaped anchor, so it asks for the instance FIRST to force the
 *    event out before the trait can be named. Without the inversion the anchor
 *    should be cut, not reordered.
 *
 * 3. EVERY STRING TAKES THE RECIPIENT'S REAL NAME, NEVER A PRONOUN (§5). That is
 *    warmer, and it sidesteps the formal/informal second person in Hindi,
 *    Punjabi and Tamil. The English hints in PROMPTS.md §2 read "what did she
 *    do?" because Ananya is the worked example; §5 governs, so they take {name}
 *    here. The Hindi is verbatim from §6 with {name} in place of अनन्या, and it
 *    is built so the verb agrees with an inanimate noun (साथ, ख़ूबी, पल, बात)
 *    rather than with the person — no gender field, no variants (§6.1).
 *
 * `id` is what FEATURES.md §3 stores as `Item.prompt_id` (NOT NULL — the
 * Stage-2 themes GROUP BY over it), paired with `prompt_version`.
 */

import { m } from '$lib/paraglide/messages.js';

/**
 * Bump when any anchor's wording changes. FEATURES.md §3 stores it per item so
 * that Stage 0's per-anchor measurements (PROMPTS.md §7) stay comparable.
 */
export const PROMPT_VERSION = 1;

export type PromptId =
	| 'showed_up'
	| 'unnoticed_strength'
	| 'moment'
	| 'said'
	| 'counterfactual'
	| 'other';

export interface PromptField {
	/** Maps to `Item.body.what_happened` / `.why_it_mattered` (FEATURES.md §3). */
	readonly key: 'what_happened' | 'why_it_mattered';
	readonly label: (name: string) => string;
	readonly hint?: (name: string) => string;
}

export interface PromptAnchor {
	readonly id: PromptId;
	readonly title: (name: string) => string;
	/** Always exactly two, fact first, significance second (PROMPTS.md §2). */
	readonly fields: readonly [PromptField, PromptField];
	/** The escape hatch is offered but is never pre-selected (PROMPTS.md §2.6). */
	readonly selectableAsDefault: boolean;
}

export const PROMPT_ANCHORS: readonly PromptAnchor[] = [
	{
		id: 'showed_up',
		title: (name) => m.prompt_showed_up_title({ name }),
		fields: [
			{
				key: 'what_happened',
				label: () => m.prompt_showed_up_f1_label(),
				hint: (name) => m.prompt_showed_up_f1_hint({ name })
			},
			{
				key: 'why_it_mattered',
				label: () => m.prompt_showed_up_f2_label(),
				hint: (name) => m.prompt_showed_up_f2_hint({ name })
			}
		],
		selectableAsDefault: true
	},
	{
		id: 'unnoticed_strength',
		title: (name) => m.prompt_unnoticed_strength_title({ name }),
		// Inverted: the instance is asked for first. See note 2 above.
		fields: [
			{
				key: 'what_happened',
				label: () => m.prompt_unnoticed_strength_f1_label(),
				hint: (name) => m.prompt_unnoticed_strength_f1_hint({ name })
			},
			{
				key: 'why_it_mattered',
				label: (name) => m.prompt_unnoticed_strength_f2_label({ name }),
				hint: () => m.prompt_unnoticed_strength_f2_hint()
			}
		],
		selectableAsDefault: true
	},
	{
		id: 'moment',
		title: (name) => m.prompt_moment_title({ name }),
		fields: [
			{
				key: 'what_happened',
				label: () => m.prompt_moment_f1_label(),
				hint: () => m.prompt_moment_f1_hint()
			},
			{ key: 'why_it_mattered', label: () => m.prompt_moment_f2_label() }
		],
		selectableAsDefault: true
	},
	{
		id: 'said',
		title: (name) => m.prompt_said_title({ name }),
		fields: [
			{
				key: 'what_happened',
				label: (name) => m.prompt_said_f1_label({ name }),
				hint: () => m.prompt_said_f1_hint()
			},
			{ key: 'why_it_mattered', label: () => m.prompt_said_f2_label() }
		],
		selectableAsDefault: true
	},
	{
		id: 'counterfactual',
		title: (name) => m.prompt_counterfactual_title({ name }),
		fields: [
			{ key: 'what_happened', label: (name) => m.prompt_counterfactual_f1_label({ name }) },
			{ key: 'why_it_mattered', label: () => m.prompt_counterfactual_f2_label() }
		],
		selectableAsDefault: true
	},
	{
		id: 'other',
		title: () => m.prompt_other_title(),
		fields: [
			{ key: 'what_happened', label: () => m.prompt_other_f1_label() },
			{ key: 'why_it_mattered', label: () => m.prompt_other_f2_label() }
		],
		// PROMPTS.md §2.6 — "always present, always last, never the default."
		selectableAsDefault: false
	}
];

/**
 * Sentinel prompt ids for items nobody was prompted to write — the owner's own
 * material through front door B (FEATURES.md §1.1). `prompt_id` is NOT NULL, so
 * these exist to stop the Stage-2 GROUP BY silently dropping self-authored
 * items (FEATURES.md §3.1).
 */
export const SELF_AUTHORED_PROMPT_IDS = [
	'self.note',
	'self.photo',
	'self.milestone',
	'self.audio',
	'import.screenshot'
] as const;

export function findAnchor(id: string): PromptAnchor | undefined {
	return PROMPT_ANCHORS.find((anchor) => anchor.id === id);
}
