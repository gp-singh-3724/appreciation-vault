/**
 * The reveal.
 *
 * TECH.md §7.1: "A missed or mistimed reveal is a ruined birthday and an
 * unrecoverable first impression — for the organizer who paid, the contributors
 * who wrote, and the recipient. It deserves more test coverage than any other
 * part of the system."
 *
 * This module is deliberately almost empty. Everything that could go wrong
 * lives somewhere it can be reasoned about:
 *
 *   rule 1 (idempotent guard)   → the `WHERE` inside app.reveal_collection
 *   rule 2 (intent, not instant)→ the tz_recompute job, nightly
 *   rule 3 (never fire late)    → `onLate` below, enforced by the runner
 *   rule 4 (moderation ≠ block) → app.reveal_collection reveals what is approved;
 *                                 this handler treats a non-zero held count as a
 *                                 metric, never as a reason to fail
 *
 * And STRATEGY.md §3: payment gates *scheduling*, not firing. Once the job row
 * exists the reveal is unconditional. Nothing here checks `paid`.
 */
import type { ClaimedJob } from '../db/contract';
import { requireUuid } from './payload';
import type { JobContext, JobHandler, JobResult } from './types';

export const revealJob: JobHandler = {
  type: 'reveal',

  // Firing on the wrong local day is worse than not firing. Hold and page.
  onLate: 'needs_attention',

  async run(job: ClaimedJob, ctx: JobContext): Promise<JobResult> {
    const collectionId = requireUuid(job.payload, 'collection_id', 'reveal');

    const result = await ctx.db.revealCollection(collectionId, ctx.clock.now());

    if (result.already_revealed) {
      // A retry, a replay, or a second worker. The guard did its job.
      return { outcome: 'noop', fields: { already_revealed: true } };
    }

    if (result.held_item_count > 0) {
      // Rule 4. The organizer stopped short; the birthday still happens. This is
      // a warning to a human, not a failure of the job.
      ctx.log.warn('reveal.moderation_incomplete', {
        collection_id: collectionId,
        held_item_count: result.held_item_count,
      });
    }

    if (result.revealed_item_count === 0) {
      // Every message was rejected, or none arrived. The reveal still completed:
      // the recipient must not be left in a scheduled state forever. Loud, but
      // not an error — there is nothing for a retry to fix.
      ctx.log.warn('reveal.empty', {
        collection_id: collectionId,
        rejected_item_count: result.rejected_item_count,
        held_item_count: result.held_item_count,
      });
    }

    return {
      outcome: 'done',
      fields: {
        already_revealed: false,
        revealed_item_count: result.revealed_item_count,
        held_item_count: result.held_item_count,
        rejected_item_count: result.rejected_item_count,
      },
    };
  },
};
