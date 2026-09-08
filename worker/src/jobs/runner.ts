/**
 * Claim → run → report. The only place a job's lifecycle is decided.
 *
 * Everything policy-shaped lives here rather than in the handlers, so that the
 * six handlers stay small enough to read in one screen and so that the rules in
 * TECH.md §7.1 are enforced once instead of six times.
 */
import type { ClaimedJob, JobOutcomeKind } from '../db/contract';
import { RpcShapeError } from '../db/contract';
import { errorFields, type Logger } from '../log';
import { JobPayloadError } from './payload';
import { handlerFor } from './registry';
import type { JobContext, JobHandler } from './types';

export interface DrainOptions {
  readonly batchSize: number;
  readonly maxBatches: number;
  /** `null` claims any due job. */
  readonly jobTypes: readonly string[] | null;
}

export interface DrainSummary {
  claimed: number;
  done: number;
  noop: number;
  needs_attention: number;
  expired: number;
  failed: number;
  batches: number;
}

function emptySummary(): DrainSummary {
  return {
    claimed: 0,
    done: 0,
    noop: 0,
    needs_attention: 0,
    expired: 0,
    failed: 0,
    batches: 0,
  };
}

/**
 * Drain the queue, one job at a time.
 *
 * Sequential on purpose. Throughput is a non-issue — TECH.md §C2: "Request
 * volume is negligible even at scale" — and a serial drain keeps the log
 * readable and the failure blast radius one job wide.
 */
export async function drainQueue(ctx: JobContext, options: DrainOptions): Promise<DrainSummary> {
  const summary = emptySummary();

  for (let batch = 0; batch < options.maxBatches; batch += 1) {
    const jobs = await ctx.db.claimJobs({
      workerId: ctx.workerId,
      limit: options.batchSize,
      jobTypes: options.jobTypes,
      now: ctx.clock.now(),
    });

    summary.batches += 1;
    summary.claimed += jobs.length;

    for (const job of jobs) {
      const outcome = await runClaimedJob(job, ctx);
      summary[outcome] += 1;
    }

    // A short batch means the queue is drained. Stop; do not spin.
    if (jobs.length < options.batchSize) break;
  }

  return summary;
}

type RunTally = 'done' | 'noop' | 'needs_attention' | 'expired' | 'failed';

/**
 * Run one leased job and report its outcome back to the database.
 *
 * Never throws. A job that explodes must not take the rest of the batch — and
 * in particular must not take a reveal — down with it.
 */
export async function runClaimedJob(job: ClaimedJob, ctx: JobContext): Promise<RunTally> {
  const log = ctx.log.with({ job_id: job.job_id, job_type: job.job_type, attempts: job.attempts });

  const handler = handlerFor(job.job_type);
  if (handler === null) {
    // A job type this worker binary does not know: a half-finished deploy, or a
    // row written by a newer schema. Fail it rather than silently completing it.
    log.error('job.unknown_type');
    await reportFailure(job, ctx, 'unknown_job_type', log);
    return 'failed';
  }

  const late = isPastDeadline(job, ctx);
  if (late && handler.onLate !== 'run_anyway') {
    // TECH.md §7.1 rule 3. The handler is never invoked.
    const lateOutcome = handler.onLate === 'needs_attention' ? 'needs_attention' : 'expired';
    const level = lateOutcome === 'needs_attention' ? 'error' : 'warn';
    log[level]('job.late', {
      not_after: job.not_after,
      late_by_seconds: lateBySeconds(job, ctx),
      outcome: lateOutcome,
    });
    await reportOutcome(job, ctx, lateOutcome, log);
    return lateOutcome;
  }
  if (late) {
    // 'run_anyway': for this job type, late is strictly better than never, so
    // the handler still runs and reports its own outcome. This warn is the only
    // trace that the window had closed.
    log.warn('job.late', {
      not_after: job.not_after,
      late_by_seconds: lateBySeconds(job, ctx),
      outcome: 'run_anyway',
    });
  }

  const startedAt = ctx.clock.now().getTime();
  try {
    const result = await handler.run(job, ctx);
    log.info('job.finished', {
      ...result.fields,
      outcome: result.outcome,
      duration_ms: ctx.clock.now().getTime() - startedAt,
    });
    await reportOutcome(job, ctx, result.outcome, log);
    return result.outcome;
  } catch (error) {
    log.error('job.failed', {
      ...errorFields(error),
      duration_ms: ctx.clock.now().getTime() - startedAt,
    });
    await reportFailure(job, ctx, errorCodeFor(error), log);
    return 'failed';
  }
}

/**
 * Run a handler that has no queue row behind it — the cron-driven ones.
 *
 * There is nothing to claim and nothing to complete, so a failure here surfaces
 * by throwing: `scheduled()` lets it propagate so Cloudflare records a failed
 * invocation. For the heartbeat that is the entire point.
 */
export async function runUnqueued(handler: JobHandler, ctx: JobContext): Promise<void> {
  const now = ctx.clock.now();
  const job: ClaimedJob = {
    job_id: `cron:${handler.type}:${now.toISOString()}`,
    job_type: handler.type,
    dedupe_key: null,
    run_at: now.toISOString(),
    not_after: null,
    attempts: 0,
    payload: {},
  };
  const log = ctx.log.with({ job_id: job.job_id, job_type: job.job_type, source: 'cron' });
  const startedAt = now.getTime();
  try {
    const result = await handler.run(job, { ...ctx, log });
    log.info('job.finished', {
      ...result.fields,
      outcome: result.outcome,
      duration_ms: ctx.clock.now().getTime() - startedAt,
    });
  } catch (error) {
    log.error('job.failed', {
      ...errorFields(error),
      duration_ms: ctx.clock.now().getTime() - startedAt,
    });
    throw error;
  }
}

/** `false` when the job is still inside its window. What to do about it is `onLate`. */
function isPastDeadline(job: ClaimedJob, ctx: JobContext): boolean {
  if (job.not_after === null) return false;
  const deadline = Date.parse(job.not_after);
  // An unparseable deadline is not permission to fire. Treat it as late.
  if (Number.isNaN(deadline)) return true;
  return ctx.clock.now().getTime() > deadline;
}

function lateBySeconds(job: ClaimedJob, ctx: JobContext): number | null {
  if (job.not_after === null) return null;
  const deadline = Date.parse(job.not_after);
  if (Number.isNaN(deadline)) return null;
  return Math.round((ctx.clock.now().getTime() - deadline) / 1000);
}

async function reportOutcome(
  job: ClaimedJob,
  ctx: JobContext,
  outcome: JobOutcomeKind,
  log: Logger,
): Promise<void> {
  try {
    await ctx.db.completeJob({ jobId: job.job_id, workerId: ctx.workerId, outcome });
  } catch (error) {
    // The work happened; only the bookkeeping failed. The lease will expire and
    // the job will be re-claimed — which is safe precisely because every
    // transition is guarded (TECH.md §7.1 rule 1).
    log.error('job.complete_failed', { ...errorFields(error), intended_outcome: outcome });
  }
}

async function reportFailure(
  job: ClaimedJob,
  ctx: JobContext,
  errorCode: string,
  log: Logger,
): Promise<void> {
  try {
    const state = await ctx.db.failJob({
      jobId: job.job_id,
      workerId: ctx.workerId,
      errorCode,
    });
    log.warn('job.retry_state', { error_code: errorCode, next_state: state });
  } catch (error) {
    log.error('job.fail_report_failed', errorFields(error));
  }
}

/**
 * A short, content-free code, written to a database column and read by humans.
 * Never an error message: PostgREST puts row values in `details` and `hint`
 * (TECH.md §6).
 */
export function errorCodeFor(error: unknown): string {
  if (error instanceof JobPayloadError) return 'bad_payload';
  if (error instanceof RpcShapeError) return 'rpc_shape';
  if (isPostgrestLike(error) && typeof error.code === 'string') {
    // supabase-js gives a failed fetch this shape with a blank code.
    if (error.code === '') return 'transport';
    return `pg:${error.code}`.slice(0, 64);
  }
  if (error instanceof Error) return error.name.slice(0, 64);
  return 'unknown';
}

function isPostgrestLike(error: unknown): error is { code?: unknown } {
  return typeof error === 'object' && error !== null && 'code' in error;
}
