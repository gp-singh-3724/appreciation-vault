/**
 * What counts as "still waiting for the organizer".
 *
 * There are four moderation states and only one of them sends a message:
 * `app.execute_reveal()` reveals `approved` and nothing else. The database's own
 * outstanding-work predicate is `moderation_state in ('pending','auto_held')`
 * (0004_scheduler.sql), and this is that predicate, in one place, so the
 * organizer screens cannot drift from it.
 *
 * `auto_held` is the state FEATURES.md §4.6 reserves for automated abuse
 * detection — a message a machine thought was worth a second look. Filing it
 * under "already decided" would be the worst possible mistake: the one message
 * most likely to need a human is the one the organizer would be told they had
 * already handled, and it would then silently never reach the recipient.
 * Nothing sets `auto_held` today, so this is latent — which is exactly why it
 * belongs in a named predicate rather than in four inline comparisons.
 *
 * Note this is a count of WORK, never of worth, and it never reaches a template
 * as an integer — see `words.ts`.
 */

export type ModerationStateLike = 'pending' | 'approved' | 'rejected' | 'auto_held';

/** Undecided: nobody has ruled on it, so it will not be sent. */
export function isUndecided(state: ModerationStateLike): boolean {
	return state === 'pending' || state === 'auto_held';
}

/** How many of these still need the organizer. */
export function countUndecided(
	messages: readonly { readonly moderationState: ModerationStateLike }[]
): number {
	return messages.filter((message) => isUndecided(message.moderationState)).length;
}
