/**
 * Nightly re-derivation of every scheduled reveal instant from its stored
 * intent.
 *
 * TECH.md §7.1 rule 2 — "Reveal intent is stored as (local_date, local_time,
 * timezone), with the instant derived and recomputed nightly. Governments change
 * DST rules with weeks of notice; an instant frozen months earlier then fires an
 * hour off, and near midnight that is the wrong *day*."
 *
 * FEATURES.md §3 puts the same thing in the object model: `reveal_local_date`,
 * `reveal_local_time`, `reveal_timezone` are the intent; `reveal_at` is derived.
 *
 * Cron-driven, not queue-driven: if the queue is wedged this still has to run,
 * because the damage from a stale instant compounds silently every night.
 */
import type { ClaimedJob } from '../db/contract';
import type { JobContext, JobHandler, JobResult } from './types';

export const tzRecomputeJob: JobHandler = {
  type: 'tz_recompute',
  // Recomputing late is strictly better than not recomputing at all.
  onLate: 'expire',

  async run(_job: ClaimedJob, ctx: JobContext): Promise<JobResult> {
    const result = await ctx.db.recomputeRevealInstants(ctx.clock.now());

    if (result.now_overdue_count > 0) {
      // A tzdata change moved an instant into the past. Those reveals are now
      // due immediately; the next queue drain picks them up, and any that are
      // past `not_after` land in needs_attention where a human sees them.
      ctx.log.warn('tz_recompute.now_overdue', {
        now_overdue_count: result.now_overdue_count,
      });
    }

    return {
      outcome: result.changed_count === 0 ? 'noop' : 'done',
      fields: {
        examined_count: result.examined_count,
        changed_count: result.changed_count,
        now_overdue_count: result.now_overdue_count,
      },
    };
  },
};
