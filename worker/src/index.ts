/**
 * Appreciation Vault — scheduled-jobs worker.
 *
 * TECH.md §5: "a `scheduled_jobs` table polled every minute. Boring, debuggable,
 * no new infra." This is that poller, plus the three cron-driven jobs that must
 * not depend on the queue they supervise.
 *
 * See worker/README.md before running anything locally: `wrangler dev` does NOT
 * fire cron triggers.
 */
import { systemClock } from './clock';
import { CRON_HEARTBEAT, CRON_NIGHTLY, CRON_QUEUE } from './crons';
import { createAppClient, SupabaseJobsPort } from './db/supabase-port';
import { readConfig, type Config, type Env } from './env';
import { createLogger, errorFields, type Logger } from './log';
import { heartbeatJob } from './jobs/heartbeat';
import { keepaliveJob, pingAuthHealth } from './jobs/keepalive';
import { QUEUE_DRIVEN_TYPES } from './jobs/registry';
import { drainQueue, runUnqueued, type DrainSummary } from './jobs/runner';
import { tzRecomputeJob } from './jobs/tz_recompute';
import type { JobContext } from './jobs/types';

// NOTE: this module exports the handler and NOTHING else. workerd treats every
// named export of the entry module as an entrypoint, so a stray `export const`
// here fails the runtime at startup. Constants live in ./crons.
export default {
  async scheduled(controller: ScheduledController, env: Env, ctx: ExecutionContext): Promise<void> {
    const work = handleScheduled(controller.cron, env);
    // Keep the isolate alive for the whole run, and still surface a throw so
    // Cloudflare records a failed invocation.
    ctx.waitUntil(work);
    await work;
  },

  async fetch(request: Request, env: Env): Promise<Response> {
    return handleFetch(request, env);
  },
} satisfies ExportedHandler<Env>;

// ── scheduled ─────────────────────────────────────────────────────────────────

async function handleScheduled(cron: string, env: Env): Promise<void> {
  const { ctx, config, log } = build(env, { cron });

  switch (cron) {
    case CRON_HEARTBEAT:
      // Must succeed. A throw here is the signal (TECH.md §7.1).
      await runUnqueued(heartbeatJob, ctx);
      return;

    case CRON_NIGHTLY:
      await runNightly(ctx, config);
      return;

    case CRON_QUEUE:
      await drainAndLog(ctx, config, QUEUE_DRIVEN_TYPES);
      return;

    default:
      // An unrecognised trigger means wrangler.jsonc and this file disagree.
      // Drain rather than do nothing: a stalled queue is the worse failure.
      log.warn('cron.unrecognised');
      await drainAndLog(ctx, config, QUEUE_DRIVEN_TYPES);
      return;
  }
}

async function runNightly(ctx: JobContext, config: Config): Promise<void> {
  // Order matters. Recompute reveal instants first (TECH.md §7.1 rule 2) so that
  // anything a tzdata change moved is already correct when the next minute's
  // drain runs.
  //
  // But a recompute failure must not cancel the ping. This cron is the ONLY
  // caller of the keepalive, and seven quiet days pause the free Supabase
  // project — TECH.md §7.0 gotcha 1: "a paused project means a tester hits an
  // error." Nothing else would surface it either: /health rides the separate
  // heartbeat trigger and stays green throughout. So the recompute error is
  // held, the ping happens regardless, and the error is rethrown afterwards so
  // Cloudflare still records a failed invocation.
  //
  // Keepalive remains best-effort in the other direction: it is swallowed, so
  // it can never mask a recompute failure.
  let recomputeError: unknown = null;
  try {
    await runUnqueued(tzRecomputeJob, ctx);
  } catch (error) {
    // Already logged as `job.failed` by runUnqueued; do not log it twice.
    recomputeError = error;
  }

  try {
    await runUnqueued(keepaliveJob, ctx);
    const status = await pingAuthHealth(config.supabaseUrl);
    ctx.log.info('keepalive.auth_probe', { status });
  } catch (error) {
    ctx.log.error('keepalive.failed', errorFields(error));
  }

  if (recomputeError !== null) throw recomputeError;
}

async function drainAndLog(
  ctx: JobContext,
  config: Config,
  jobTypes: readonly string[] | null,
): Promise<DrainSummary> {
  const summary = await drainQueue(ctx, {
    batchSize: config.batchSize,
    maxBatches: config.maxBatches,
    jobTypes,
  });

  // Only emit the roll-up when something happened. An idle minute is the common
  // case and 1,440 empty log lines a day would bury the ones that matter.
  if (summary.claimed > 0 || summary.failed > 0 || summary.needs_attention > 0) {
    ctx.log.info('queue.drained', { ...summary });
  }
  return summary;
}

// ── fetch ─────────────────────────────────────────────────────────────────────

async function handleFetch(request: Request, env: Env): Promise<Response> {
  let built;
  try {
    built = build(env, { source: 'fetch' });
  } catch (error) {
    // Missing bindings. Names only — one of them is a service-role key.
    return json({ status: 'misconfigured' }, 500, errorNameOf(error));
  }
  const { ctx, config } = built;

  const url = new URL(request.url);
  const authorized = isAuthorized(request, config);

  if (request.method === 'GET' && url.pathname === '/health') {
    return liveness(ctx, config, authorized);
  }

  if (request.method === 'GET' && url.pathname === '/health/reveal') {
    // Alerted on separately from /health, per TECH.md §7.1: "Monitor it
    // specifically, alert on it separately from everything else."
    return revealHealth(ctx, authorized);
  }

  if (url.pathname === '/admin/run') {
    if (request.method !== 'POST') return json({ error: 'method_not_allowed' }, 405);
    if (!authorized) return json({ error: 'unauthorized' }, 401);
    return adminRun(request, ctx, config);
  }

  return json({ error: 'not_found' }, 404);
}

async function liveness(ctx: JobContext, config: Config, authorized: boolean): Promise<Response> {
  let health;
  try {
    health = await ctx.db.workerHealth(ctx.clock.now());
  } catch (error) {
    ctx.log.error('health.query_failed', errorFields(error));
    return json({ status: 'down', reason: 'database_unreachable' }, 503);
  }

  const age = health.heartbeat_age_seconds;
  const stale = age === null || age > config.heartbeatStaleSeconds;

  // A missing or stale beat is the only liveness signal there is: a dead worker
  // produces no errors at all (TECH.md §7.1).
  const body: Record<string, unknown> = {
    status: stale ? 'down' : 'ok',
    ...(stale ? { reason: age === null ? 'never_beat' : 'stale_heartbeat' } : {}),
  };
  if (authorized) {
    body['heartbeat_age_seconds'] = age;
    body['heartbeat_stale_seconds'] = config.heartbeatStaleSeconds;
    body['pending_count'] = health.pending_count;
    body['running_count'] = health.running_count;
    body['overdue_count'] = health.overdue_count;
  }
  return json(body, stale ? 503 : 200);
}

async function revealHealth(ctx: JobContext, authorized: boolean): Promise<Response> {
  let health;
  try {
    health = await ctx.db.workerHealth(ctx.clock.now());
  } catch (error) {
    ctx.log.error('health.query_failed', errorFields(error));
    return json({ status: 'down', reason: 'database_unreachable' }, 503);
  }

  // `needs_attention` is where a reveal lands when it arrived past `not_after`
  // (TECH.md §7.1 rule 3: "page a human"). Any value above zero is a page.
  //
  // `overdue_count` is reported but does not fail the probe: with a one-minute
  // poll it is briefly non-zero in normal operation, and a flapping page is a
  // page nobody reads.
  const needsAttention = health.needs_attention_count > 0;
  const body: Record<string, unknown> = {
    status: needsAttention ? 'needs_attention' : 'ok',
    needs_attention_count: health.needs_attention_count,
  };
  if (authorized) {
    body['overdue_count'] = health.overdue_count;
    body['pending_count'] = health.pending_count;
  }
  return json(body, needsAttention ? 503 : 200);
}

/**
 * Manual trigger. Two uses:
 *  - replaying a reveal after an incident (TECH.md §7.1: "make it idempotent and
 *    replayable"), which is safe because every transition is guarded;
 *  - exercising a cron path in production, where /__scheduled does not exist.
 */
async function adminRun(request: Request, ctx: JobContext, config: Config): Promise<Response> {
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return json({ error: 'invalid_json' }, 400);
  }
  const cron = readString(body, 'cron') ?? CRON_QUEUE;
  ctx.log.info('admin.run', { cron });

  try {
    switch (cron) {
      case CRON_HEARTBEAT:
        await runUnqueued(heartbeatJob, ctx);
        return json({ ran: 'heartbeat' });
      case CRON_NIGHTLY:
        await runNightly(ctx, config);
        return json({ ran: 'nightly' });
      case CRON_QUEUE: {
        const summary = await drainAndLog(ctx, config, QUEUE_DRIVEN_TYPES);
        return json({ ran: 'queue', ...summary });
      }
      default:
        return json({ error: 'unknown_cron' }, 400);
    }
  } catch (error) {
    ctx.log.error('admin.run_failed', errorFields(error));
    return json({ error: 'run_failed' }, 500);
  }
}

// ── wiring ────────────────────────────────────────────────────────────────────

function build(
  env: Env,
  baseFields: Record<string, string>,
): { ctx: JobContext; config: Config; log: Logger } {
  const config = readConfig(env);
  const log = createLogger({ level: config.logLevel }, { worker_id: config.workerId, ...baseFields });
  const db = new SupabaseJobsPort(createAppClient(config.supabaseUrl, config.serviceRoleKey));
  return {
    config,
    log,
    ctx: { db, clock: systemClock, log, workerId: config.workerId },
  };
}

function isAuthorized(request: Request, config: Config): boolean {
  if (config.adminToken === null) return false;
  const header = request.headers.get('authorization');
  if (header === null || !header.startsWith('Bearer ')) return false;
  return constantTimeEquals(header.slice('Bearer '.length), config.adminToken);
}

function constantTimeEquals(a: string, b: string): boolean {
  const encoder = new TextEncoder();
  const left = encoder.encode(a);
  const right = encoder.encode(b);
  // Length is not secret; compare it directly, then still walk the full buffer.
  let diff = left.length === right.length ? 0 : 1;
  const max = Math.max(left.length, right.length);
  for (let i = 0; i < max; i += 1) {
    diff |= (left[i] ?? 0) ^ (right[i] ?? 0);
  }
  return diff === 0;
}

function readString(body: unknown, key: string): string | null {
  if (typeof body !== 'object' || body === null) return null;
  const value: unknown = (body as Record<string, unknown>)[key];
  return typeof value === 'string' ? value : null;
}

function errorNameOf(error: unknown): string | undefined {
  return error instanceof Error ? error.name : undefined;
}

function json(body: unknown, status = 200, errorName?: string): Response {
  const payload = errorName === undefined ? body : { ...(body as object), error: errorName };
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
    },
  });
}
