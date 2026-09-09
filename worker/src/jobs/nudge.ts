/**
 * Reminds contributors who have a link and have not written yet
 * (STRATEGY.md §4: "See who has written, nudge who has not").
 *
 * Late is harmless — a nudge that missed its slot is simply stale, and sending
 * it after the deadline would be worse than dropping it. So `expire`, not
 * `needs_attention`: paging a human at 3am for a missed reminder trains people
 * to ignore the pager that the reveal job depends on.
 */
import type { ClaimedJob } from '../db/contract';
import { requireUuid } from './payload';
import type { JobContext, JobHandler, JobResult } from './types';

export const nudgeJob: JobHandler = {
  type: 'nudge',
  onLate: 'expire',

  async run(job: ClaimedJob, ctx: JobContext): Promise<JobResult> {
    const collectionId = requireUuid(job.payload, 'collection_id', 'nudge');

    const result = await ctx.db.sendCollectionNudge(collectionId, ctx.clock.now());

    if (result.skipped) {
      // Guard matched nothing: the collection has already moved past `collecting`.
      return { outcome: 'noop', fields: { collection_id: collectionId, skipped: true } };
    }

    return {
      outcome: 'done',
      fields: { collection_id: collectionId, notified_count: result.notified_count },
    };
  },
};
