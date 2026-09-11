/**
 * Everything the worker does, in one module that a test can drive.
 *
 * index.ts is the Cloudflare entry point and exports the handler object and
 * nothing else (workerd treats every named export of the entry module as an
 * entrypoint). The logic lives here so that the cron paths and the HTTP surface
 * can be exercised with an in-memory `SchedulerRpc`, a fake clock and a
 * captured log — no Docker, no Supabase, no network.
 *
 * THE SHAPE OF THE WORK
 * ---------------------
 * The database owns the queue. `public.scheduler_tick` (migration 0007, over
 * `app.tick` in 0004) claims due jobs with FOR UPDATE SKIP LOCKED, runs each one
 * in its own subtransaction, reaps expired leases, holds anything past
 * `not_after` for a human (TECH.md §7.1 rule 3) and records the heartbeat. So
 * every cron trigger does the same first thing — tick — and differs only in
 * what it does afterwards:
 *
 *   * * * * *    tick.
 *   every 5 min  tick, then read `scheduler_health` and THROW if the heartbeat
 *                is stale. A dead queue produces a perfectly clean error rate;
 *                this is the invocation that must fail when nothing ran
 *                (TECH.md §7.1: "a job every five minutes that must succeed").
 *   8 3 * * *    tick, then the Auth keepalive (TECH.md §7.0 gotcha 1). The
 *                nightly tz recompute of §7.1 rule 2 is the database's own
 *                `maintenance.recompute_reveals` job; the tick runs it.
 *
 * WHAT IS NEVER LOGGED
 * --------------------
 * `scheduler_tick().results[].result` is the per-job blob `app.run_job` builds.
 * It is opaque here and it never reaches the logger: only the scalar counts
 * from `summariseTick` do (TECH.md §6: "No message content in logs. Ever.").
 */
import { systemClock, type Clock } from './clock';
import { CRON_HEARTBEAT, CRON_NIGHTLY, CRON_QUEUE } from './crons';
import { createServiceClient } from './db/client';
import {
  schedulerHealth,
  schedulerTick,
  summariseTick,
  type SchedulerHealth,
  type SchedulerRpc,
} from './db/scheduler-tick';
import { readConfig, type Config, type Env } from './env';
import { pingAuthHealth } from './keepalive';
import { createLogger, errorFields, type Logger } from './log';

// ── dependencies ──────────────────────────────────────────────────────────────

/** What a run needs from the outside world. Production builds these from the
 *  bindings; tests hand in fakes. */
export interface Deps {
  readonly rpc: SchedulerRpc;
  readonly clock: Clock;
  readonly fetch: typeof fetch;
  /** Log sink. Defaults to the console. */
  readonly sink?: (line: string) => void;
}

export type DepsFactory = (config: Config) => Deps;

export const productionDeps: DepsFactory = (config) => ({
  rpc: createServiceClient(config.supabaseUrl, config.serviceRoleKey),
  clock: systemClock,
  fetch: (input, init) => fetch(input, init),
});

interface Run {
  readonly config: Config;
  readonly deps: Deps;
  readonly log: Logger;
}

/** Thrown by the five-minute trigger when the tick ran and the heartbeat is still
 *  stale. Its message is a literal; it is safe to log. */
export class HeartbeatStaleError extends Error {
  override readonly name = 'HeartbeatStaleError';
}

/** Scalar roll-up of one trigger's worth of ticks. Safe to log and to return
 *  from /admin/run. */
export interface TickSummary {
  batches: number;
  claimed: number;
  ok: number;
  failed: number;
  handled: number;
  held: number;
  unhandled: number;
}

// ── scheduled ─────────────────────────────────────────────────────────────────

export async function handleScheduled(
  cron: string,
  env: Env,
  deps: DepsFactory = productionDeps,
): Promise<void> {
  const run = build(env, { cron }, deps);

  switch (cron) {
    case CRON_QUEUE:
      await tick(run);
      return;

    case CRON_HEARTBEAT:
      await tick(run);
      await assertHeartbeatFresh(run);
      return;

    case CRON_NIGHTLY:
      await runNightly(run);
      return;

    default:
      // An unrecognised trigger means wrangler.jsonc and crons.ts disagree.
      // Tick rather than do nothing: a stalled queue is the worse failure.
      run.log.warn('cron.unrecognised');
      await tick(run);
      return;
  }
}

/**
 * Tick until the queue is drained or `maxBatches` is reached.
 *
 * `app.tick` claims at most `p_limit` jobs per call. A full batch means there
 * may be more due; a short one means the queue is empty. Bounded so that a
 * pathological backlog cannot pin one invocation open indefinitely — the next
 * minute's trigger picks up the rest.
 */
async function tick(run: Run): Promise<TickSummary> {
  const { config, deps, log } = run;
  const summary: TickSummary = {
    batches: 0,
    claimed: 0,
    ok: 0,
    failed: 0,
    handled: 0,
    held: 0,
    unhandled: 0,
  };

  for (;;) {
    let outcome;
    try {
      outcome = await schedulerTick(deps.rpc, config.workerId, config.batchSize);
    } catch (error) {
      // Code only, never the message: a PostgREST error can quote a row.
      log.error('tick.failed', { ...errorFields(error), ...summary });
      throw error;
    }

    const counts = summariseTick(outcome);
    summary.batches += 1;
    summary.claimed += counts.ok + counts.failed;
    summary.ok += counts.ok;
    summary.failed += counts.failed;
    summary.handled += counts.handled;
    summary.held += counts.held;
    summary.unhandled += counts.unhandled;

    if (counts.ok + counts.failed < config.batchSize) break;
    if (summary.batches >= config.maxBatches) break;
  }

  // Only emit the roll-up when something happened. An idle minute is the common
  // case and 1,440 empty log lines a day would bury the ones that matter.
  if (summary.claimed > 0 || summary.held > 0) {
    log.info('tick', { ...summary });
  }
  if (summary.held > 0) {
    // A reveal past the end of the recipient's local day, deliberately not
    // fired. /health/reveal is already 503; this is the log-side trace.
    log.error('tick.held_for_human', { held: summary.held });
  }
  if (summary.failed > 0) {
    // The database has already scheduled the retry (app.fail_job). Once a job
    // burns max_attempts it lands in `failed`, which /health/reveal surfaces.
    log.warn('tick.jobs_failed', { failed: summary.failed });
  }
  if (summary.unhandled > 0) {
    // app.tick only claims app.internal_job_types(), so this cannot happen
    // unless the two disagree. Say so; do not silently count it as done.
    //
    // There is no job type this worker claims and the database does not run:
    // app.worker_job_types() is empty on purpose (migration 0012 §3), and
    // app.enqueue_job refuses any type that nothing claims — which is what
    // stops a pending row with no handler from sitting in the queue forever,
    // inflating due_now and overdue on scheduler_health. If a notify or email
    // job type is ever added for this worker to run, it goes in that SQL list
    // and gets a branch here; until then this warning means exactly what it
    // says, and it should never fire.
    log.warn('tick.unhandled_job_type', { unhandled: summary.unhandled });
  }
  return summary;
}

/**
 * The five-minute supervisor. The tick just ran; if the heartbeat is still stale then
 * the heartbeat job is not being run — wedged in `needs_attention`, exhausted
 * into `failed`, or the queue is broken in a way that returns cleanly. Throw,
 * so Cloudflare records a failed invocation even when no external probe is
 * watching /health.
 */
async function assertHeartbeatFresh(run: Run): Promise<void> {
  const health = await schedulerHealth(run.deps.rpc);
  const age = heartbeatAge(health.last_heartbeat_at, run.deps.clock.now());
  if (age.stale(run.config.heartbeatStaleSeconds)) {
    run.log.error('heartbeat.stale', {
      reason: age.reason,
      heartbeat_age_seconds: age.seconds,
      heartbeat_stale_seconds: run.config.heartbeatStaleSeconds,
    });
    throw new HeartbeatStaleError(`heartbeat ${age.reason}`);
  }
  run.log.debug('heartbeat.ok', { heartbeat_age_seconds: age.seconds });
}

async function runNightly(run: Run): Promise<void> {
  // A tick failure must not cancel the ping. This cron is the ONLY caller of
  // the keepalive, and seven quiet days pause the free Supabase project —
  // TECH.md §7.0 gotcha 1: "a paused project means a tester hits an error".
  // Postgres is kept awake by the tick itself; Auth (GoTrue) is not, and
  // magic-link login depends on it. So the tick error is held, the ping happens
  // regardless, and the error is rethrown so Cloudflare still records a failed
  // invocation.
  //
  // The ping is best-effort in the other direction: `pingAuthHealth` never
  // throws, so it can never mask a tick failure.
  let tickError: unknown = null;
  try {
    await tick(run);
  } catch (error) {
    // Already logged as `tick.failed`; do not log it twice.
    tickError = error;
  }

  const status = await pingAuthHealth(run.config.supabaseUrl, run.deps.fetch);
  if (status === null) run.log.error('keepalive.failed');
  else run.log.info('keepalive.auth_probe', { status });

  if (tickError !== null) throw tickError;
}

// ── fetch ─────────────────────────────────────────────────────────────────────

export async function handleFetch(
  request: Request,
  env: Env,
  deps: DepsFactory = productionDeps,
): Promise<Response> {
  let run: Run;
  try {
    run = build(env, { source: 'fetch' }, deps);
  } catch (error) {
    // Missing bindings. Names only — one of them is a service-role key.
    return json({ status: 'misconfigured' }, 500, errorNameOf(error));
  }

  const url = new URL(request.url);
  const authorized = isAuthorized(request, run.config);

  if (request.method === 'GET' && url.pathname === '/health') {
    return liveness(run, authorized);
  }

  if (request.method === 'GET' && url.pathname === '/health/reveal') {
    // Alerted on separately from /health, per TECH.md §7.1: "Monitor it
    // specifically, alert on it separately from everything else."
    return revealHealth(run, authorized);
  }

  if (url.pathname === '/admin/run') {
    if (request.method !== 'POST') return json({ error: 'method_not_allowed' }, 405);
    if (!authorized) return json({ error: 'unauthorized' }, 401);
    return adminRun(request, run);
  }

  return json({ error: 'not_found' }, 404);
}

async function readHealth(run: Run): Promise<SchedulerHealth | null> {
  try {
    return await schedulerHealth(run.deps.rpc);
  } catch (error) {
    run.log.error('health.query_failed', errorFields(error));
    return null;
  }
}

/** Liveness. A missing or stale beat is the only signal there is: a dead
 *  worker produces no errors at all (TECH.md §7.1). */
async function liveness(run: Run, authorized: boolean): Promise<Response> {
  const health = await readHealth(run);
  if (health === null) return json({ status: 'down', reason: 'database_unreachable' }, 503);

  const age = heartbeatAge(health.last_heartbeat_at, run.deps.clock.now());
  const stale = age.stale(run.config.heartbeatStaleSeconds);

  const body: Record<string, unknown> = {
    status: stale ? 'down' : 'ok',
    ...(stale ? { reason: age.reason } : {}),
  };
  if (authorized) {
    body['heartbeat_age_seconds'] = age.seconds;
    body['heartbeat_stale_seconds'] = run.config.heartbeatStaleSeconds;
    Object.assign(body, queueCounts(health));
  }
  return json(body, stale ? 503 : 200);
}

/**
 * The reveal probe. Two ways a job stops being retried, both pages:
 *
 *  - `held_for_human`: a reveal arrived past `not_after` and was deliberately
 *    NOT fired (TECH.md §7.1 rule 3). Needs a person within the hour.
 *  - `failed`: a job that burned every one of its `max_attempts`. Nothing in
 *    the database will touch it again, so unless this probe says so it is a
 *    reveal that silently never happens.
 *
 * And one way the probe itself stops being trustworthy, which is also not ok:
 *
 *  - `failed` is `null`: the RPC did not report the count at all. The same
 *    principle as `heartbeatAge`'s unreadable beat — "unknown" and "fine" must
 *    never look the same — so this is `degraded` with a 503, never `ok` with a
 *    zero that means "nobody looked". PostgREST exposes no other route to the
 *    count (schema `app` is not exposed, and nothing in `public` reads
 *    `scheduled_jobs`), so there is no fallback to try; the honest answer is
 *    that the probe is blind.
 *
 * `overdue` is reported but does not fail the probe: with a one-minute poll it
 * is briefly non-zero in normal operation, and a flapping page is a page nobody
 * reads.
 */
async function revealHealth(run: Run, authorized: boolean): Promise<Response> {
  const health = await readHealth(run);
  if (health === null) return json({ status: 'down', reason: 'database_unreachable' }, 503);

  const held = health.held_for_human;
  const failed = health.failed;
  const blind = failed === null;
  if (blind) run.log.error('health.failed_count_unavailable');

  const page = held > 0 || (failed !== null && failed > 0);
  const status = page ? 'needs_attention' : blind ? 'degraded' : 'ok';

  const body: Record<string, unknown> = {
    status,
    ...(blind ? { reason: 'failed_count_unavailable' } : {}),
    needs_attention_count: held,
    failed_count: failed,
    ...(blind ? { failed_count_reported: false } : {}),
  };
  if (authorized) Object.assign(body, queueCounts(health));
  return json(body, page || blind ? 503 : 200);
}

function queueCounts(health: SchedulerHealth): Record<string, number | null> {
  return {
    due_now_count: health.due_now,
    overdue_count: health.overdue,
    claimed_count: health.claimed,
    needs_attention_count: health.held_for_human,
    failed_count: health.failed,
  };
}

/**
 * Manual trigger. Two uses:
 *  - replaying a tick after an incident (TECH.md §7.1: "make it idempotent and
 *    replayable"), which is safe because every transition is guarded in SQL;
 *  - exercising a cron path in production, where /__scheduled does not exist.
 */
async function adminRun(request: Request, run: Run): Promise<Response> {
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return json({ error: 'invalid_json' }, 400);
  }
  const cron = readString(body, 'cron') ?? CRON_QUEUE;
  run.log.info('admin.run', { cron });

  try {
    switch (cron) {
      case CRON_QUEUE:
        return json({ ran: 'queue', ...(await tick(run)) });
      case CRON_HEARTBEAT: {
        const summary = await tick(run);
        await assertHeartbeatFresh(run);
        return json({ ran: 'heartbeat', ...summary });
      }
      case CRON_NIGHTLY:
        await runNightly(run);
        return json({ ran: 'nightly' });
      default:
        return json({ error: 'unknown_cron' }, 400);
    }
  } catch (error) {
    // Already logged where it happened. Name only, never the message.
    return json({ error: 'run_failed' }, 500, errorNameOf(error));
  }
}

// ── heartbeat age ─────────────────────────────────────────────────────────────

interface HeartbeatAge {
  /** Whole seconds since the beat; `null` when there is no usable beat. */
  readonly seconds: number | null;
  /** Why it would be stale. Meaningful only when `stale()` is true. */
  readonly reason: 'never_beat' | 'unreadable_heartbeat' | 'stale_heartbeat';
  stale(thresholdSeconds: number): boolean;
}

function heartbeatAge(lastHeartbeatAt: string | null, now: Date): HeartbeatAge {
  if (lastHeartbeatAt === null) {
    return { seconds: null, reason: 'never_beat', stale: () => true };
  }
  const beat = new Date(lastHeartbeatAt).getTime();
  if (Number.isNaN(beat)) {
    // The RPC returned a string Date cannot read. Treat as stale — the point of
    // the probe is that "unknown" and "fine" must never look the same.
    return { seconds: null, reason: 'unreadable_heartbeat', stale: () => true };
  }
  // Clamped: the database clock a few seconds ahead of this isolate is not a
  // heartbeat from the future.
  const seconds = Math.max(0, Math.floor((now.getTime() - beat) / 1000));
  return {
    seconds,
    reason: 'stale_heartbeat',
    stale: (threshold) => seconds > threshold,
  };
}

// ── wiring ────────────────────────────────────────────────────────────────────

function build(env: Env, baseFields: Record<string, string>, factory: DepsFactory): Run {
  const config = readConfig(env);
  const deps = factory(config);
  const log = createLogger(
    { level: config.logLevel, sink: deps.sink },
    { worker_id: config.workerId, ...baseFields },
  );
  return { config, deps, log };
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
