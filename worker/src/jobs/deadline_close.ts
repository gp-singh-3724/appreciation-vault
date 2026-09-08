/**
 * Closes a collection to new contributions at its deadline: `collecting` →
 * `moderating` (FEATURES.md §3, `Collection.state`).
 *
 * Running this late is safe — it only stops accepting new writes — so lateness
 * neither pages nor holds. What must NOT happen is skipping it entirely,
 * because the organizer's moderation window (FEATURES.md §4.6) starts here: a
 * collection left in `collecting` keeps taking contributions past its deadline,
 * never opens for moderation, and is then revealed unmoderated.
 *
 * Hence `run_anyway` rather than `expire`. `expire` reads like "run it late" and
 * is not: the runner returns before the handler, marks the row expired, and the
 * collection is stranded with one warn line to show for it. These rows should
 * carry no `not_after` at all (see db/contract.ts), and `run_anyway` is what
 * makes that a belt-and-braces rule rather than a load-bearing one.
 */
import type { ClaimedJob } from '../db/contract';
import { requireUuid } from './payload';
import type { JobContext, JobHandler, JobResult } from './types';

export const deadlineCloseJob: JobHandler = {
  type: 'deadline_close',
  onLate: 'run_anyway',

  async run(job: ClaimedJob, ctx: JobContext): Promise<JobResult> {
    const collectionId = requireUuid(job.payload, 'collection_id', 'deadline_close');

    const result = await ctx.db.closeCollectionContributions(collectionId, ctx.clock.now());

    if (!result.changed) {
      // Already closed, cancelled, or revealed. Nothing to do.
      return { outcome: 'noop', fields: { collection_id: collectionId, changed: false } };
    }

    return {
      outcome: 'done',
      fields: {
        collection_id: collectionId,
        changed: true,
        submitted_item_count: result.submitted_item_count,
        pending_moderation_count: result.pending_moderation_count,
      },
    };
  },
};
