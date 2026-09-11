/**
 * The worker's cron paths and HTTP surface, driven end to end against the
 * in-memory `SchedulerRpc`.
 *
 * Every test here would have FAILED against the previous implementation: the
 * old port called `claim_jobs`, `reveal_collection`, `worker_health` and
 * `record_heartbeat(p_worker_id)`, none of which exist over PostgREST, and the
 * fake answers every function that is not `scheduler_tick` or
 * `scheduler_health` with the PGRST202 that PostgREST actually returns.
 */
import { describe, expect, it } from 'vitest';
import { CRON_HEARTBEAT, CRON_NIGHTLY, CRON_QUEUE } from '../src/crons';
import { handleFetch, handleScheduled, HeartbeatStaleError } from '../src/handlers';
import {
  ADMIN_TOKEN,
  events,
  harness,
  healthRow,
  NOW,
  record,
  secondsAgo,
  testEnv,
  tickRow,
} from './fakes';

const ENV = testEnv();

function get(path: string, token?: string): Request {
  return new Request(`https://worker.test${path}`, {
    method: 'GET',
    headers: token === undefined ? {} : { authorization: `Bearer ${token}` },
  });
}

function post(path: string, body: unknown, token?: string): Request {
  return new Request(`https://worker.test${path}`, {
    method: 'POST',
    headers: {
      'content-type': 'application/json',
      ...(token === undefined ? {} : { authorization: `Bearer ${token}` }),
    },
    body: JSON.stringify(body),
  });
}

async function bodyOf(res: Response): Promise<Record<string, unknown>> {
  return (await res.json()) as Record<string, unknown>;
}

// ── scheduled ─────────────────────────────────────────────────────────────────

describe('the queue trigger', () => {
  it('calls public.scheduler_tick with the worker id and batch size, and nothing else', async () => {
    const h = harness();
    await handleScheduled(CRON_QUEUE, ENV, h.deps);

    expect(h.rpc.calls).toEqual([{ fn: 'scheduler_tick', args: { p_worker: 'test', p_limit: 2 } }]);
  });

  it('keeps ticking while batches come back full, and stops on a short one', async () => {
    const h = harness();
    // JOB_BATCH_SIZE is 2. Two full batches, then one job: three calls.
    h.rpc.ticks = [
      tickRow({ ok: 2, results: [row(1), row(2)] }),
      tickRow({ ok: 1, failed: 1, results: [row(3)] }),
      tickRow({ ok: 1, results: [row(5)] }),
      tickRow({ ok: 2, results: [row(6), row(7)] }), // never reached
    ];
    await handleScheduled(CRON_QUEUE, ENV, h.deps);

    expect(h.rpc.callsTo('scheduler_tick')).toHaveLength(3);
    const summary = record(h.lines, 'tick');
    expect(summary).toMatchObject({ batches: 3, claimed: 5, ok: 4, failed: 1, handled: 4 });
  });

  it('never exceeds JOB_MAX_BATCHES even when the queue keeps answering full', async () => {
    const h = harness();
    h.rpc.ticks = [tickRow({ ok: 2, results: [row(1), row(2)] })];
    await handleScheduled(CRON_QUEUE, ENV, h.deps);

    expect(h.rpc.callsTo('scheduler_tick')).toHaveLength(3); // JOB_MAX_BATCHES
  });

  it('is silent on an idle minute', async () => {
    const h = harness();
    await handleScheduled(CRON_QUEUE, ENV, h.deps);
    expect(h.lines).toEqual([]);
  });

  it('propagates a PostgREST error so Cloudflare records a failed invocation, logging only the code', async () => {
    const h = harness();
    h.rpc.ticks = [
      {
        code: 'PGRST106',
        message: 'The schema must be one of the following: public, graphql_public',
        details: null,
        hint: null,
      },
    ];

    await expect(handleScheduled(CRON_QUEUE, ENV, h.deps)).rejects.toMatchObject({ code: 'PGRST106' });
    const failed = record(h.lines, 'tick.failed');
    expect(failed).toMatchObject({ error_kind: 'postgrest', error_code: 'PGRST106', error_message: null });
    expect(h.lines.join('\n')).not.toContain('schema must be');
  });

  it('propagates a transport failure with no message at all', async () => {
    const h = harness();
    h.rpc.ticks = [new TypeError('fetch failed: ECONNREFUSED 127.0.0.1:54321')];

    await expect(handleScheduled(CRON_QUEUE, ENV, h.deps)).rejects.toBeInstanceOf(TypeError);
    expect(record(h.lines, 'tick.failed')).toMatchObject({ error_kind: 'runtime', error_code: 'TypeError' });
  });

  it('a held reveal (past not_after) is logged as an error, not counted as done', async () => {
    const h = harness();
    h.rpc.ticks = [
      tickRow({
        ok: 1,
        results: [{ job_id: 9, held: true, reason: 'past_not_after' }],
      }),
    ];
    await handleScheduled(CRON_QUEUE, ENV, h.deps);

    expect(record(h.lines, 'tick.held_for_human')).toMatchObject({ level: 'error', held: 1 });
    expect(record(h.lines, 'tick')).toMatchObject({ held: 1, handled: 0 });
  });

  it('refuses a tick whose shape is not the contract', async () => {
    const h = harness();
    h.rpc.ticks = [{ worker: 'test', ok: '0', failed: 0, results: [] }];

    await expect(handleScheduled(CRON_QUEUE, ENV, h.deps)).rejects.toMatchObject({ name: 'RpcShapeError' });
  });

  it('ticks on an unrecognised cron rather than doing nothing', async () => {
    const h = harness();
    await handleScheduled('13 13 * * *', ENV, h.deps);
    expect(h.rpc.callsTo('scheduler_tick')).toHaveLength(1);
    expect(events(h.lines)).toContain('cron.unrecognised');
  });
});

describe('the five-minute trigger', () => {
  it('ticks, then reads scheduler_health', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, 60) });
    await handleScheduled(CRON_HEARTBEAT, ENV, h.deps);

    expect(h.rpc.calls.map((c) => c.fn)).toEqual(['scheduler_tick', 'scheduler_health']);
  });

  it('THROWS when the heartbeat is stale, so a queue that runs nothing is a failed invocation', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, 901) });

    await expect(handleScheduled(CRON_HEARTBEAT, ENV, h.deps)).rejects.toBeInstanceOf(HeartbeatStaleError);
    expect(record(h.lines, 'heartbeat.stale')).toMatchObject({
      reason: 'stale_heartbeat',
      heartbeat_age_seconds: 901,
      heartbeat_stale_seconds: 900,
    });
  });

  it('THROWS when there has never been a beat', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: null });

    await expect(handleScheduled(CRON_HEARTBEAT, ENV, h.deps)).rejects.toBeInstanceOf(HeartbeatStaleError);
    expect(record(h.lines, 'heartbeat.stale')).toMatchObject({ reason: 'never_beat' });
  });

  it('does not throw at exactly the threshold', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, 900) });
    await expect(handleScheduled(CRON_HEARTBEAT, ENV, h.deps)).resolves.toBeUndefined();
  });
});

describe('the nightly trigger', () => {
  it('ticks, then pings Auth', async () => {
    const h = harness();
    await handleScheduled(CRON_NIGHTLY, ENV, h.deps);

    expect(h.rpc.callsTo('scheduler_tick')).toHaveLength(1);
    expect(h.fetches).toEqual(['http://supabase.test/auth/v1/health']);
    expect(record(h.lines, 'keepalive.auth_probe')).toMatchObject({ status: 200 });
  });

  it('still pings Auth when the tick fails, and still fails the invocation', async () => {
    const h = harness();
    h.rpc.ticks = [new TypeError('fetch failed')];

    await expect(handleScheduled(CRON_NIGHTLY, ENV, h.deps)).rejects.toBeInstanceOf(TypeError);
    expect(h.fetches).toHaveLength(1);
  });

  it('a failed ping is logged and never thrown', async () => {
    const h = harness();
    h.authStatus = null;
    await expect(handleScheduled(CRON_NIGHTLY, ENV, h.deps)).resolves.toBeUndefined();
    expect(events(h.lines)).toContain('keepalive.failed');
  });
});

// ── fetch ─────────────────────────────────────────────────────────────────────

describe('GET /health', () => {
  it('is 200 ok when the heartbeat is fresh', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, 120) });
    const res = await handleFetch(get('/health'), ENV, h.deps);

    expect(res.status).toBe(200);
    expect(await bodyOf(res)).toEqual({ status: 'ok' });
  });

  it('is 503 never_beat before the first beat', async () => {
    const h = harness();
    const res = await handleFetch(get('/health'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'down', reason: 'never_beat' });
  });

  it('is 503 stale_heartbeat past HEARTBEAT_STALE_SECONDS', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, 901) });
    const res = await handleFetch(get('/health'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'down', reason: 'stale_heartbeat' });
  });

  it('is 503 unreadable_heartbeat when the timestamp cannot be parsed — unknown is not fine', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: 'yesterday-ish' });
    const res = await handleFetch(get('/health'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'down', reason: 'unreadable_heartbeat' });
  });

  it('is 503 database_unreachable when scheduler_health cannot be called', async () => {
    const h = harness();
    h.rpc.health = new TypeError('fetch failed');
    const res = await handleFetch(get('/health'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'down', reason: 'database_unreachable' });
  });

  it('is 503 database_unreachable when the RPC does not exist (PGRST202) — the bug that shipped', async () => {
    const h = harness();
    h.rpc.health = { code: 'PGRST202', message: 'Could not find the function', details: null, hint: null };
    const res = await handleFetch(get('/health'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(record(h.lines, 'health.query_failed')).toMatchObject({ error_code: 'PGRST202' });
  });

  it('carries the queue counts only with the admin bearer', async () => {
    const h = harness();
    h.rpc.health = healthRow({
      last_heartbeat_at: secondsAgo(NOW, 30),
      due_now: 4,
      overdue: 1,
      held_for_human: 0,
      claimed: 2,
      failed: 0,
    });
    const anonymous = await bodyOf(await handleFetch(get('/health'), ENV, h.deps));
    expect(Object.keys(anonymous)).toEqual(['status']);

    const admin = await bodyOf(await handleFetch(get('/health', ADMIN_TOKEN), ENV, h.deps));
    expect(admin).toEqual({
      status: 'ok',
      heartbeat_age_seconds: 30,
      heartbeat_stale_seconds: 900,
      due_now_count: 4,
      overdue_count: 1,
      claimed_count: 2,
      needs_attention_count: 0,
      failed_count: 0,
    });
  });

  it('a wrong bearer gets the anonymous body', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, 30) });
    const body = await bodyOf(await handleFetch(get('/health', 'nope'), ENV, h.deps));
    expect(Object.keys(body)).toEqual(['status']);
  });

  it('a database clock slightly ahead is age 0, not a heartbeat from the future', async () => {
    const h = harness();
    h.rpc.health = healthRow({ last_heartbeat_at: secondsAgo(NOW, -5) });
    const body = await bodyOf(await handleFetch(get('/health', ADMIN_TOKEN), ENV, h.deps));
    expect(body).toMatchObject({ status: 'ok', heartbeat_age_seconds: 0 });
  });
});

describe('GET /health/reveal', () => {
  it('is 200 ok when nothing is held and nothing has failed', async () => {
    const h = harness();
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(200);
    expect(await bodyOf(res)).toEqual({ status: 'ok', needs_attention_count: 0, failed_count: 0 });
  });

  it('is 503 when a job is held for a human (past not_after)', async () => {
    const h = harness();
    h.rpc.health = healthRow({ held_for_human: 1 });
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'needs_attention', needs_attention_count: 1, failed_count: 0 });
  });

  it('is 503 when a job has exhausted max_attempts and landed in failed', async () => {
    // Nothing in the database retries a `failed` row. Without this, a reveal
    // that burned eight attempts overnight is a reveal that silently never
    // happens.
    const h = harness();
    h.rpc.health = healthRow({ failed: 1 });
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'needs_attention', needs_attention_count: 0, failed_count: 1 });
  });

  it('is 503 degraded when the RPC does not report the failed count — a blind probe is not an ok probe', async () => {
    // A reveal that burned eight attempts overnight lands in `failed`; if the
    // RPC does not say how many are there, "ok" is a guess, not a verdict.
    // Same principle as unreadable_heartbeat above: unknown is not fine.
    const h = harness();
    h.rpc.health = healthRow();
    delete h.rpc.health['failed'];
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({
      status: 'degraded',
      reason: 'failed_count_unavailable',
      needs_attention_count: 0,
      failed_count: null,
      failed_count_reported: false,
    });
    expect(record(h.lines, 'health.failed_count_unavailable')).toMatchObject({ level: 'error' });
  });

  it('a held job still pages as needs_attention even while the failed count is unknown', async () => {
    const h = harness();
    h.rpc.health = healthRow({ held_for_human: 2 });
    delete h.rpc.health['failed'];
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toMatchObject({ status: 'needs_attention', needs_attention_count: 2, failed_count: null });
  });

  it('a null failed count from the RPC is the same blind spot as a missing one', async () => {
    const h = harness();
    h.rpc.health = healthRow({ failed: null });
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toMatchObject({ status: 'degraded', failed_count_reported: false });
  });

  it('does not page on overdue alone (a one-minute poll is briefly overdue in normal operation)', async () => {
    const h = harness();
    h.rpc.health = healthRow({ overdue: 3, due_now: 3 });
    const res = await handleFetch(get('/health/reveal', ADMIN_TOKEN), ENV, h.deps);
    expect(res.status).toBe(200);
    expect(await bodyOf(res)).toMatchObject({ status: 'ok', overdue_count: 3 });
  });

  it('is 503 database_unreachable when the RPC fails', async () => {
    const h = harness();
    h.rpc.health = new TypeError('fetch failed');
    const res = await handleFetch(get('/health/reveal'), ENV, h.deps);
    expect(res.status).toBe(503);
    expect(await bodyOf(res)).toEqual({ status: 'down', reason: 'database_unreachable' });
  });
});

describe('POST /admin/run', () => {
  it('is 401 without the bearer and 405 for GET', async () => {
    const h = harness();
    expect((await handleFetch(post('/admin/run', {}), ENV, h.deps)).status).toBe(401);
    expect((await handleFetch(get('/admin/run', ADMIN_TOKEN), ENV, h.deps)).status).toBe(405);
    expect(h.rpc.calls).toEqual([]);
  });

  it('is disabled entirely when ADMIN_TOKEN is unset', async () => {
    const h = harness();
    const env = testEnv({ ADMIN_TOKEN: undefined });
    const res = await handleFetch(post('/admin/run', {}, ADMIN_TOKEN), env, h.deps);
    expect(res.status).toBe(401);
  });

  it('runs a tick and returns the scalar summary', async () => {
    const h = harness();
    h.rpc.ticks = [tickRow({ ok: 1, results: [row(1, { result: { secret: 'never returned' } })] })];
    const res = await handleFetch(post('/admin/run', { cron: CRON_QUEUE }, ADMIN_TOKEN), ENV, h.deps);

    expect(res.status).toBe(200);
    const body = await bodyOf(res);
    expect(body).toEqual({
      ran: 'queue',
      batches: 1,
      claimed: 1,
      ok: 1,
      failed: 0,
      handled: 1,
      held: 0,
      unhandled: 0,
    });
    expect(JSON.stringify(body)).not.toContain('never returned');
  });

  it('defaults to the queue cron and rejects an unknown one', async () => {
    const h = harness();
    expect((await handleFetch(post('/admin/run', {}, ADMIN_TOKEN), ENV, h.deps)).status).toBe(200);
    expect(h.rpc.callsTo('scheduler_tick')).toHaveLength(1);

    const bad = await handleFetch(post('/admin/run', { cron: '0 0 1 1 *' }, ADMIN_TOKEN), ENV, h.deps);
    expect(bad.status).toBe(400);
  });

  it('reports a stale heartbeat as run_failed with the error name only', async () => {
    const h = harness();
    const res = await handleFetch(post('/admin/run', { cron: CRON_HEARTBEAT }, ADMIN_TOKEN), ENV, h.deps);
    expect(res.status).toBe(500);
    expect(await bodyOf(res)).toEqual({ error: 'HeartbeatStaleError' });
  });

  it('is 400 on a body that is not JSON', async () => {
    const h = harness();
    const req = new Request('https://worker.test/admin/run', {
      method: 'POST',
      headers: { authorization: `Bearer ${ADMIN_TOKEN}` },
      body: '{not json',
    });
    expect((await handleFetch(req, ENV, h.deps)).status).toBe(400);
  });
});

describe('misconfiguration', () => {
  it('is a 500 that names the binding and never echoes a value', async () => {
    const h = harness();
    const res = await handleFetch(get('/health'), testEnv({ SUPABASE_SERVICE_ROLE_KEY: '' }), h.deps);
    expect(res.status).toBe(500);
    expect(await bodyOf(res)).toEqual({ status: 'misconfigured', error: 'ConfigError' });
  });

  it('anything else is 404', async () => {
    const h = harness();
    expect((await handleFetch(get('/'), ENV, h.deps)).status).toBe(404);
  });
});

function row(id: number, extra: Record<string, unknown> = {}): Record<string, unknown> {
  return { job_id: id, handled: true, job_type: 'heartbeat', ...extra };
}
