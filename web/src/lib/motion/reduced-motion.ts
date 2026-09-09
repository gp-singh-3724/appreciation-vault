/**
 * `prefers-reduced-motion`, as one reactive value for the whole app.
 *
 * DESIGN.md §6 — "Respect Reduce Motion. A full ceremony is genuinely harmful
 * with a vestibular disorder." This is deliberately a single import rather than
 * a media query repeated per component: a reveal that honours the setting in
 * four places out of five is a reveal that does not honour it.
 *
 * Svelte's `prefersReducedMotion` is a live `MediaQuery`, so a reader who
 * changes the setting mid-reveal is picked up without a reload.
 */

import { prefersReducedMotion } from 'svelte/motion';

export { prefersReducedMotion };

/**
 * Non-reactive read, for code that runs once (a plan built at open time).
 * `MediaQuery.current` is `false` during SSR, which is the right answer: the
 * server renders the sealed state and nothing has moved yet.
 */
export function reducedMotionNow(): boolean {
	return prefersReducedMotion.current;
}
