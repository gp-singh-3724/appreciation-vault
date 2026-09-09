/**
 * The bridge between the two places the anchors are named.
 *
 * `$lib/prompts.ts` calls them `showed_up`, `unnoticed_strength`, `moment`,
 * `said`, `counterfactual`, `other`. The database calls them `anchor.showed_up`,
 * `anchor.good_at`, `anchor.moment`, `anchor.said`, `anchor.gone_worse`,
 * `anchor.something_else` (supabase/migrations/0001_schema.sql, seeded in
 * PROMPTS.md §2 order by `ordinal`).
 *
 * The two sets are not the same strings, and they cannot be made the same by
 * renaming one side: `public.prompt.id` carries a CHECK constraint
 * (`^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$`) that requires the dotted namespace,
 * because the same column also holds the `self.*` and `import.*` sentinels
 * (FEATURES.md §3.1). So the mapping is explicit, exhaustive, and lives here.
 *
 * `Item.prompt_id` is the single highest-leverage measurement in the product
 * (FEATURES.md §3.1, PROMPTS.md §7). A silent mismatch here would not break the
 * form — it would produce a submit that fails with "unknown anchor", or worse,
 * a corpus tagged with the wrong anchor. Hence the exhaustive `Record` type: a
 * new anchor in `$lib/prompts.ts` fails to compile until it is mapped.
 */

import type { PromptId } from '$lib/prompts';

/** `PromptId` → `public.prompt.id`. Exhaustive by type. */
export const DB_ANCHOR_ID: Readonly<Record<PromptId, string>> = {
	showed_up: 'anchor.showed_up',
	unnoticed_strength: 'anchor.good_at',
	moment: 'anchor.moment',
	said: 'anchor.said',
	counterfactual: 'anchor.gone_worse',
	other: 'anchor.something_else'
};

const REVERSE: ReadonlyMap<string, PromptId> = new Map(
	Object.entries(DB_ANCHOR_ID).map(([promptId, dbId]) => [dbId, promptId as PromptId])
);

/** `public.prompt.id` → `PromptId`, or undefined for a sentinel or an unknown row. */
export function promptIdFromDb(dbId: string): PromptId | undefined {
	return REVERSE.get(dbId);
}
