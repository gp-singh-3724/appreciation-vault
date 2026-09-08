/**
 * Keeps the Supabase project awake.
 *
 * TECH.md §7.0 gotcha 1 — "Supabase free projects pause after 7 days of
 * inactivity. A 12-tester/14-day closed test will have quiet days, and a paused
 * project means a tester hits an error. Keep a cron ping alive, or go Pro."
 *
 * Why this exists alongside the heartbeat, which already hits Postgres every
 * five minutes: the heartbeat is a *diagnostic* and could reasonably be pointed
 * elsewhere, throttled, or disabled during an incident. Pausing a project is
 * not recoverable inside a tester's patience window, so the anti-pause ping is
 * its own named job with its own reason to exist. It also touches Auth (GoTrue),
 * which the heartbeat does not, and which magic-link login depends on.
 *
 * Delete this job the day the project moves to Supabase Pro.
 */
import type { ClaimedJob } from '../db/contract';
import type { JobContext, JobHandler, JobResult } from './types';

export const keepaliveJob: JobHandler = {
  type: 'keepalive',
  // Daily, against a 7-day window. One skipped run is not interesting.
  onLate: 'expire',

  async run(_job: ClaimedJob, ctx: JobContext): Promise<JobResult> {
    const result = await ctx.db.keepalivePing(ctx.clock.now());
    return {
      outcome: 'done',
      fields: { pinged_at: result.pinged_at },
    };
  },
};

/**
 * The Auth half of the ping. Kept out of `JobsPort` because it is not a database
 * call: GoTrue's health endpoint is unauthenticated and returns no user data.
 *
 * Failure is logged and swallowed — the Postgres ping is what actually prevents
 * the pause, and a flaky auth probe must never fail a job that would then retry.
 */
export async function pingAuthHealth(
  supabaseUrl: string,
  fetchImpl: typeof fetch = fetch,
): Promise<number | null> {
  try {
    const response = await fetchImpl(`${supabaseUrl}/auth/v1/health`, { method: 'GET' });
    return response.status;
  } catch {
    return null;
  }
}
