import { deadlineCloseJob } from './deadline_close';
import { heartbeatJob } from './heartbeat';
import { keepaliveJob } from './keepalive';
import { nudgeJob } from './nudge';
import { revealJob } from './reveal';
import { tzRecomputeJob } from './tz_recompute';
import type { JobHandler, JobType } from './types';

export const HANDLERS: Readonly<Record<JobType, JobHandler>> = {
  reveal: revealJob,
  nudge: nudgeJob,
  deadline_close: deadlineCloseJob,
  tz_recompute: tzRecomputeJob,
  heartbeat: heartbeatJob,
  keepalive: keepaliveJob,
};

/**
 * Job types the queue drain is allowed to claim.
 *
 * `heartbeat`, `tz_recompute` and `keepalive` are driven by their own cron
 * triggers and are excluded here — see the comment in heartbeat.ts for why the
 * heartbeat in particular must not depend on the queue it is monitoring. Their
 * handlers stay in the registry so a row of that type can still be enqueued and
 * replayed by hand.
 */
export const QUEUE_DRIVEN_TYPES: readonly JobType[] = ['reveal', 'nudge', 'deadline_close'];

export function handlerFor(jobType: string): JobHandler | null {
  return Object.prototype.hasOwnProperty.call(HANDLERS, jobType)
    ? (HANDLERS[jobType as JobType] ?? null)
    : null;
}
