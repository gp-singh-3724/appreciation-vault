import type { Clock } from '../clock';
import type { ClaimedJob } from '../db/contract';
import type { JobsPort } from '../db/port';
import type { LogFields, Logger } from '../log';

export const JOB_TYPES = [
  'reveal',
  'nudge',
  'deadline_close',
  'tz_recompute',
  'heartbeat',
  'keepalive',
] as const;

export type JobType = (typeof JOB_TYPES)[number];

export function isJobType(value: string): value is JobType {
  return (JOB_TYPES as readonly string[]).includes(value);
}

/**
 * What to do when the worker picks a job up after its `not_after`.
 *
 * TECH.md §7.1 rule 3 — "A late reveal must never fire silently. Arriving at
 * 23:50 local is late but still a birthday; 00:10 the next day is the wrong day,
 * and firing it is worse than holding it. Past `not_after` → `needs_attention`
 * and page a human."
 *
 * Not every job deserves that. A nudge that missed its window is just stale.
 */
export type LatenessPolicy =
  /** Hold it, do not run it, page a human. */
  | 'needs_attention'
  /** Drop it quietly. Running late would have been harmless; so is not running. */
  | 'expire'
  /**
   * Run it late.
   *
   * For a job whose transition must happen eventually — where arriving after
   * the window is survivable but skipping it strands the row — neither of the
   * two policies above is right: both return before the handler is ever
   * invoked. The runner logs a `job.late` warn and then runs the handler
   * normally.
   */
  | 'run_anyway';

export interface JobContext {
  readonly db: JobsPort;
  readonly clock: Clock;
  readonly log: Logger;
  readonly workerId: string;
}

export interface JobResult {
  /**
   * `noop` means the guarded `WHERE` matched nothing — the transition had
   * already happened. That is a success, not a failure (TECH.md §7.1 rule 1).
   */
  readonly outcome: 'done' | 'noop';
  /** Scalar metrics for the log line. Never anything derived from a message. */
  readonly fields: LogFields;
}

export interface JobHandler {
  readonly type: JobType;
  readonly onLate: LatenessPolicy;
  run(job: ClaimedJob, ctx: JobContext): Promise<JobResult>;
}
