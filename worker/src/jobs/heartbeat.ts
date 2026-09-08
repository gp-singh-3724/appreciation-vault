/**
 * The heartbeat.
 *
 * TECH.md §7.1: "The heartbeat matters more than the error rate. A dead worker
 * produces a perfectly clean error rate. Schedule a job every five minutes that
 * must succeed — it is the only thing that distinguishes 'nothing went wrong'
 * from 'nothing ran.'"
 *
 * Two consequences that are easy to get wrong and are both deliberate here:
 *
 *  1. **It is driven by its own cron trigger, not by the job queue.** A
 *     heartbeat claimed through `app.claim_jobs` cannot detect a broken
 *     `app.claim_jobs` — it would simply stop beating with no error anywhere,
 *     which is the exact failure mode it exists to catch. Keeping it on a
 *     separate trigger means a wedged queue still writes a beat, and /health
 *     still reports the queue backing up.
 *
 *  2. **The alert lives outside the worker.** Nothing in here can page anyone
 *     when the worker is not running. The beat writes a timestamp; an external
 *     probe polls /health and alerts on staleness. See worker/README.md.
 */
import type { ClaimedJob } from '../db/contract';
import type { JobContext, JobHandler, JobResult } from './types';

/** Beats further apart than this mean invocations were dropped. */
export const EXPECTED_INTERVAL_SECONDS = 300;
const MISSED_BEAT_THRESHOLD_SECONDS = EXPECTED_INTERVAL_SECONDS * 2;

export const heartbeatJob: JobHandler = {
  type: 'heartbeat',
  // A late beat is still a beat, and it is the evidence of the gap.
  onLate: 'expire',

  async run(_job: ClaimedJob, ctx: JobContext): Promise<JobResult> {
    const result = await ctx.db.recordHeartbeat(ctx.workerId, ctx.clock.now());

    const gap = result.seconds_since_previous;
    if (gap !== null && gap > MISSED_BEAT_THRESHOLD_SECONDS) {
      // We are alive now, but we were not. Record the gap explicitly: this is
      // the only artefact a silent outage leaves behind.
      ctx.log.warn('heartbeat.gap', {
        seconds_since_previous: gap,
        expected_interval_seconds: EXPECTED_INTERVAL_SECONDS,
      });
    }

    return {
      outcome: 'done',
      fields: { seconds_since_previous: gap },
    };
  },
};
