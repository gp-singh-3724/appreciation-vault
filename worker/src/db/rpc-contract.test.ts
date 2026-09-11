/**
 * The test that was missing.
 *
 * Every other worker test runs against an in-memory `SchedulerRpc`, so a suite
 * of 231 tests passed while the port called five RPCs that do not exist and two
 * with the wrong arguments — and while the entire scheduler schema was
 * unreachable over HTTP. Fakes validate the fake; only this file validates the
 * contract, because only this file talks to PostgREST.
 *
 * WHEN IT RUNS
 * ------------
 * - `AV_LIVE_URL` unset: every test is skipped, so `npm test` stays green on a
 *   machine with no stack running.
 * - `AV_LIVE_URL` set (CI's `database` job sets it; locally, `make db-up`
 *   then `AV_LIVE_URL=http://127.0.0.1:54321 npx vitest run
 *   src/db/rpc-contract.test.ts`): the stack MUST answer. An unreachable stack
 *   is a failure, not a skip — a skip here is exactly the silence that let the
 *   original bug ship.
 *
 * It calls `scheduler_tick` for real, which runs due jobs against the local
 * database (heartbeat, maintenance, any seeded reveal). The §7.1 scenario at
 * the bottom also creates, pays and schedules a collection, moves its reveal
 * job around the `not_after` boundary through `psql` (`AV_LIVE_DB_URL`,
 * defaulting to the local stack's Postgres) and pauses pg_cron while it runs.
 * Run it against a local stack only, never against anything real.
 */
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { handleFetch, handleScheduled } from '../handlers';
import { CRON_QUEUE } from '../crons';
import { ADMIN_TOKEN, testEnv } from '../../test/fakes';
import {
  assertJwtSecret,
  LOCAL_DB_URL,
  LOCAL_JWT_SECRET,
  mintUserJwt,
  organizerAuthUserId,
  pauseDatabasePoller,
  scalar,
  sql,
  utcDatePlus,
  type PausedPoller,
} from '../../test/live-stack';

const LIVE_URL = process.env.AV_LIVE_URL;
// The local Supabase demo service-role JWT; `supabase status` prints it as
// SERVICE_ROLE_KEY. Not a secret — it is the same on every local stack.
const SERVICE_KEY =
  process.env.AV_LIVE_SERVICE_KEY ??
  process.env.AV_SERVICE_KEY ??
  'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6InNlcnZpY2Vfcm9sZSIsImV4cCI6MTk4MzgxMjk5Nn0.EGIM96RAZx35lJzdJsyH-qQwv8Hdp7fsn3W0YpN81IU';
const ANON_KEY =
  'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9.CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0';

async function reachable(url: string): Promise<boolean> {
  try {
    const r = await fetch(`${url}/rest/v1/`, { headers: { apikey: SERVICE_KEY } });
    return r.status < 500;
  } catch {
    return false;
  }
}

async function rpc(fn: string, body: unknown, key: string = SERVICE_KEY): Promise<Response> {
  return fetch(`${LIVE_URL}/rest/v1/rpc/${fn}`, {
    method: 'POST',
    headers: {
      apikey: key,
      Authorization: `Bearer ${key}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(body),
  });
}

if (LIVE_URL !== undefined && !(await reachable(LIVE_URL))) {
  // Module-level throw: the whole file fails to collect, which vitest reports
  // as a failed file. Deliberate — see "WHEN IT RUNS" above.
  throw new Error(`AV_LIVE_URL is set to ${LIVE_URL} but PostgREST does not answer there`);
}

describe.skipIf(LIVE_URL === undefined)('the scheduler RPC surface actually exists', () => {
  it('public.scheduler_tick is reachable with the arguments the worker sends, and answers in the contract shape', async () => {
    // Exactly what worker/src/db/scheduler-tick.ts sends: p_worker + p_limit.
    const res = await rpc('scheduler_tick', { p_worker: 'contract-test', p_limit: 5 });
    expect(res.status, await res.clone().text()).toBe(200);
    const body = (await res.json()) as Record<string, unknown>;
    expect(body['worker']).toBe('contract-test');
    expect(typeof body['ok']).toBe('number');
    expect(typeof body['failed']).toBe('number');
    expect(Array.isArray(body['results'])).toBe(true);
    for (const row of body['results'] as Array<Record<string, unknown>>) {
      expect(typeof row['job_id']).toBe('number');
      // Every row is either handled/unhandled or held (TECH.md §7.1 rule 3).
      expect(typeof row['handled'] === 'boolean' || row['held'] === true).toBe(true);
    }
  });

  it('a replayed tick is a no-op that reports success (TECH.md §7.1: idempotent, replayable)', async () => {
    await rpc('scheduler_tick', { p_worker: 'contract-test', p_limit: 50 });
    const res = await rpc('scheduler_tick', { p_worker: 'contract-test', p_limit: 50 });
    expect(res.status).toBe(200);
    const body = (await res.json()) as { ok: number; failed: number; results: unknown[] };
    // Nothing is due twice within the same second; a second tick must not
    // re-run or fail anything.
    expect(body.failed).toBe(0);
  });

  it('public.scheduler_health reports the fields the worker parses, with the types it parses', async () => {
    const res = await rpc('scheduler_health', {});
    expect(res.status, await res.clone().text()).toBe(200);
    const h = (await res.json()) as Record<string, unknown>;
    // TECH.md §7.1: the heartbeat is the only thing separating "nothing went
    // wrong" from "nothing ran"; held_for_human is a reveal that passed the end
    // of the recipient's local day and needs a person, not a retry.
    for (const k of ['due_now', 'overdue', 'held_for_human', 'claimed']) {
      expect(typeof h[k], k).toBe('number');
    }
    // A tick just ran (previous test), so the heartbeat job has fired at least
    // once and the timestamp must parse — the worker treats an unparseable
    // one as stale.
    expect(typeof h['last_heartbeat_at']).toBe('string');
    expect(Number.isNaN(new Date(h['last_heartbeat_at'] as string).getTime())).toBe(false);
    // `failed` — jobs that exhausted max_attempts — is REQUIRED. Nothing in the
    // database retries a failed row, so a reveal that lands there is lost
    // unless this RPC reports it; the worker answers /health/reveal with a 503
    // `degraded` while the count is missing. This assertion is what keeps the
    // database CI job red until scheduler_health reports it (0007 does not).
    expect(
      typeof h['failed'],
      "scheduler_health must report 'failed' (count of app.scheduled_jobs where state = 'failed')",
    ).toBe('number');
  });

  it('the internal app schema stays unreachable over HTTP', async () => {
    // app also holds stamp(), current_person_id() and the sealing helpers.
    // Exposing the schema to fix the worker would have been the wrong fix.
    const direct = await rpc('tick', { p_worker: 'x' });
    expect(direct.status).toBeGreaterThanOrEqual(400);

    const viaProfile = await fetch(`${LIVE_URL}/rest/v1/rpc/tick`, {
      method: 'POST',
      headers: {
        apikey: SERVICE_KEY,
        Authorization: `Bearer ${SERVICE_KEY}`,
        'Content-Type': 'application/json',
        'Content-Profile': 'app',
      },
      body: JSON.stringify({ p_worker: 'x' }),
    });
    expect(viaProfile.status).toBeGreaterThanOrEqual(400);
  });

  it('the RPCs the old port called still do not exist — nothing may have been added to make it "work"', async () => {
    for (const fn of ['claim_jobs', 'reveal_collection', 'worker_health', 'record_heartbeat', 'keepalive_ping']) {
      const res = await rpc(fn, {});
      expect(res.status, fn).toBe(404);
    }
  });

  it('neither scheduler RPC is reachable with the anon key', async () => {
    const tick = await rpc('scheduler_tick', { p_worker: 'attacker', p_limit: 5 }, ANON_KEY);
    expect(tick.status).toBeGreaterThanOrEqual(400);
    const health = await rpc('scheduler_health', {}, ANON_KEY);
    expect(health.status).toBeGreaterThanOrEqual(400);
  });
});

// ── TECH.md §7.1 through the worker's own surface ─────────────────────────────
//
// The reveal scheduler "deserves more test coverage than any other part of the
// system". These run the real path — public.create_collection →
// mark_collection_paid → schedule_reveal → app.tick / run_job /
// sweep_not_after / fail_job — and assert through what the worker actually
// deploys: handleScheduled (the cron trigger) and handleFetch (/health/reveal),
// wired with productionDeps against the live stack.
//
// What cannot be driven from outside: the clock. `not_after` is compared with
// `clock_timestamp()`, so "the recipient's local day has ended" is staged by
// moving the job's `not_after` with one psql UPDATE, then everything is
// observed through the worker. The finding that asked for this suggested
// scheduling a collection whose reveal date is yesterday; that path does not
// exist — public.schedule_reveal refuses `reveal_at <= now()` (0004 §2) — so
// the job is scheduled honestly, in the future, and time is moved instead.

const DB_URL = process.env.AV_LIVE_DB_URL ?? LOCAL_DB_URL;
const JWT_SECRET = process.env.AV_LIVE_JWT_SECRET ?? LOCAL_JWT_SECRET;

/** The worker as deployed, pointed at the live stack. Logs at error only: this
 *  suite's output should be assertions, not the worker's own JSON lines. */
const LIVE_ENV = testEnv({
  SUPABASE_URL: LIVE_URL ?? '',
  SUPABASE_SERVICE_ROLE_KEY: SERVICE_KEY,
  WORKER_ID: 'contract-test',
  JOB_BATCH_SIZE: '50',
  JOB_MAX_BATCHES: '3',
  LOG_LEVEL: 'error',
});

async function workerTick(): Promise<void> {
  await handleScheduled(CRON_QUEUE, LIVE_ENV);
}

async function revealProbe(): Promise<{ status: number; body: Record<string, unknown> }> {
  const res = await handleFetch(
    new Request('https://worker.test/health/reveal', {
      headers: { authorization: `Bearer ${ADMIN_TOKEN}` },
    }),
    LIVE_ENV,
  );
  return { status: res.status, body: (await res.json()) as Record<string, unknown> };
}

async function healthCounts(): Promise<{ held: number; failed: unknown }> {
  const res = await rpc('scheduler_health', {});
  const h = (await res.json()) as Record<string, unknown>;
  return { held: h['held_for_human'] as number, failed: h['failed'] };
}

async function collectionState(id: string): Promise<string> {
  const res = await fetch(`${LIVE_URL}/rest/v1/collection?id=eq.${id}&select=state`, {
    headers: { apikey: SERVICE_KEY, Authorization: `Bearer ${SERVICE_KEY}` },
  });
  const rows = (await res.json()) as Array<{ state: string }>;
  return rows[0]?.state ?? '<missing>';
}

function job(id: number): { state: string; last_error: string; attempts: number } {
  const row = sql(
    DB_URL,
    `select state, coalesce(last_error, ''), attempts from app.scheduled_jobs where id = ${id}`,
  )[0];
  if (row === undefined) throw new Error(`job ${id} does not exist`);
  const [state = '', last_error = '', attempts = '0'] = row.split('|');
  return { state, last_error, attempts: Number(attempts) };
}

describe.skipIf(LIVE_URL === undefined)('TECH.md §7.1: the reveal boundary, through the worker', () => {
  const REVEAL_DATE = utcDatePlus(3); // safely in the future in every zone
  const TZ = 'Asia/Kolkata'; // no DST: the end of the local day is arithmetic

  let poller: PausedPoller;
  let organizerJwt: string;
  let collectionId: string;
  let jobId: number;
  let failedJobId: number | null = null;

  beforeAll(async () => {
    await assertJwtSecret(JWT_SECRET, SERVICE_KEY);
    organizerJwt = await mintUserJwt(JWT_SECRET, organizerAuthUserId(DB_URL));
    poller = pauseDatabasePoller(DB_URL);
  });

  afterAll(() => {
    // Leave the stack as found: the poller back on, and the deliberately
    // exhausted job gone so it does not page a developer's /health/reveal.
    if (failedJobId !== null) sql(DB_URL, `delete from app.scheduled_jobs where id = ${failedJobId}`);
    poller?.resume();
  });

  it('an organizer creates, pays for and schedules a reveal; not_after is the end of the recipient’s local day', async () => {
    const created = await rpc(
      'create_collection',
      {
        p_recipient_name: 'Contract Test Recipient',
        p_recipient_timezone: TZ,
        p_recipient_locale: 'en',
        p_occasion: 'birthday',
        p_reveal_local_date: REVEAL_DATE,
        p_reveal_local_time: '09:00',
        p_deadline_local_date: utcDatePlus(2),
        p_surprise: true,
      },
      organizerJwt,
    );
    expect(created.status, await created.clone().text()).toBe(200);
    collectionId = (await created.json()) as string;
    expect(collectionId).toMatch(/^[0-9a-f-]{36}$/);

    // Payment is the webhook's job: service_role, never the organizer.
    const paid = await rpc('mark_collection_paid', {
      p_collection_id: collectionId,
      p_provider: 'razorpay',
      p_payment_ref: `contract-test:${collectionId}`,
      p_currency: 'INR',
      p_amount_minor: 49900,
    });
    expect(paid.status, await paid.clone().text()).toBe(204);

    const scheduled = await rpc('schedule_reveal', { p_collection_id: collectionId }, organizerJwt);
    expect(scheduled.status, await scheduled.clone().text()).toBe(200);
    const body = (await scheduled.json()) as {
      job_id: number;
      run_at: string;
      not_after: string;
    };
    jobId = body.job_id;
    expect(typeof jobId).toBe('number');
    // 09:00 IST is 03:30Z; the day ends at 18:29:59.999999Z (rule 3: not_after
    // = end of the recipient's LOCAL day, derived in SQL from the intent).
    expect(body.run_at).toMatch(new RegExp(`^${REVEAL_DATE}T03:30:00`));
    expect(body.not_after).toMatch(new RegExp(`^${REVEAL_DATE}T18:29:59\\.999999`));
    expect(await collectionState(collectionId)).toBe('scheduled');
  });

  it('a tick before run_at leaves it alone', async () => {
    await workerTick();
    expect(job(jobId)).toMatchObject({ state: 'pending', attempts: 0 });
    expect(await collectionState(collectionId)).toBe('scheduled');
  });

  it('past not_after the tick HOLDS the reveal for a human and never fires it', async () => {
    const before = await healthCounts();

    // The recipient's day ended an hour ago and nobody ran the job in time.
    expect(
      sql(
        DB_URL,
        `update app.scheduled_jobs
            set run_at = clock_timestamp() - interval '2 hours',
                not_after = clock_timestamp() - interval '1 hour'
          where id = ${jobId} and state = 'pending' returning id`,
      ),
    ).toHaveLength(1);

    await workerTick();

    expect(job(jobId)).toMatchObject({ state: 'needs_attention', last_error: 'past_not_after' });
    expect(await collectionState(collectionId)).toBe('scheduled'); // not revealed on the wrong day
    expect((await healthCounts()).held).toBe(before.held + 1);

    // ...and the probe the human is paged from says so.
    const probe = await revealProbe();
    expect(probe.status).toBe(503);
    expect(probe.body).toMatchObject({ status: 'needs_attention' });
    expect(probe.body['needs_attention_count']).toBeGreaterThanOrEqual(1);
  });

  it('replaying the tick does not fire a held job, and does not count it twice', async () => {
    const before = await healthCounts();
    await workerTick();
    await workerTick();
    expect(job(jobId)).toMatchObject({ state: 'needs_attention', last_error: 'past_not_after' });
    expect(await collectionState(collectionId)).toBe('scheduled');
    expect((await healthCounts()).held).toBe(before.held);
  });

  it('a job claimed in time but run past not_after is held by run_job itself, not fired', async () => {
    // The other half of rule 3: the sweep runs before the claim, so this is the
    // narrow window it cannot cover — a job already 'claimed' with a live lease
    // whose not_after passed. Staged exactly so; the worker's tick must then
    // neither run it nor report it done.
    expect(
      sql(
        DB_URL,
        `update app.scheduled_jobs
            set state = 'claimed', lease_owner = 'contract-test',
                lease_expires_at = clock_timestamp() + interval '5 minutes',
                run_at = clock_timestamp() - interval '2 hours',
                not_after = clock_timestamp() - interval '1 hour'
          where id = ${jobId} returning id`,
      ),
    ).toHaveLength(1);

    await workerTick();

    expect(job(jobId)).toMatchObject({ state: 'needs_attention', last_error: 'past_not_after' });
    expect(await collectionState(collectionId)).toBe('scheduled');
  });

  it('put back in time by a human, the same job fires: the worker tick runs the reveal', async () => {
    // The operator's replay (TECH.md §7.1: "idempotent and replayable").
    expect(
      sql(
        DB_URL,
        `update app.scheduled_jobs
            set state = 'pending', lease_owner = null, lease_expires_at = null,
                run_at = clock_timestamp() - interval '1 minute',
                not_after = clock_timestamp() + interval '1 hour',
                last_error = null
          where id = ${jobId} returning id`,
      ),
    ).toHaveLength(1);

    // Raw RPC this once, to see the per-job result row the worker never logs.
    const res = await rpc('scheduler_tick', { p_worker: 'contract-test', p_limit: 50 });
    expect(res.status).toBe(200);
    const body = (await res.json()) as {
      ok: number;
      failed: number;
      results: Array<Record<string, unknown>>;
    };
    const mine = body.results.find((r) => r['job_id'] === jobId);
    expect(mine, JSON.stringify(body)).toMatchObject({ handled: true, job_type: 'reveal' });
    expect(mine?.['result']).toMatchObject({ already_revealed: false });

    expect(job(jobId)).toMatchObject({ state: 'done' });
    expect(await collectionState(collectionId)).toBe('revealed');
  });

  it('replaying the same reveal job reveals once (rule 1: a guarded transition, not an action)', async () => {
    // A duplicate delivery: the same job row, pending again.
    sql(
      DB_URL,
      `update app.scheduled_jobs
          set state = 'pending', run_at = clock_timestamp() - interval '1 minute'
        where id = ${jobId}`,
    );
    const res = await rpc('scheduler_tick', { p_worker: 'contract-test', p_limit: 50 });
    const body = (await res.json()) as { failed: number; results: Array<Record<string, unknown>> };
    const mine = body.results.find((r) => r['job_id'] === jobId);
    expect(mine).toMatchObject({ handled: true, job_type: 'reveal' });
    // The replay succeeded having done nothing.
    expect(mine?.['result']).toMatchObject({ already_revealed: true, revealed: 0 });
    expect(body.failed).toBe(0);
    expect(job(jobId)).toMatchObject({ state: 'done' });
    expect(await collectionState(collectionId)).toBe('revealed');
  });

  it('a job that exhausts max_attempts lands in failed, and the probe pages for it', async () => {
    // A reveal for a collection that does not exist raises 23503 in
    // execute_reveal every time. Stage it one attempt from the limit.
    const before = await healthCounts();
    failedJobId = Number(
      scalar(
        DB_URL,
        `select app.enqueue_job('reveal', 'contract-test:exhausted:' || gen_random_uuid()::text,
                                clock_timestamp() - interval '1 minute', null,
                                jsonb_build_object('collection_id', gen_random_uuid()))`,
      ),
    );
    sql(DB_URL, `update app.scheduled_jobs set attempts = max_attempts - 1 where id = ${failedJobId}`);

    await workerTick();

    expect(job(failedJobId)).toMatchObject({ state: 'failed', last_error: 'sqlstate:23503' });

    // Nothing in the database will ever retry that row. The ONLY thing between
    // it and silence is scheduler_health reporting it and /health/reveal paging.
    const after = await healthCounts();
    expect(
      typeof after.failed,
      "scheduler_health must report 'failed' — without it an exhausted reveal is invisible",
    ).toBe('number');
    expect(after.failed).toBe((before.failed as number) + 1);

    const probe = await revealProbe();
    expect(probe.status).toBe(503);
    expect(probe.body).toMatchObject({ status: 'needs_attention' });
    expect(probe.body['failed_count']).toBeGreaterThanOrEqual(1);
  });

  it('a further tick does not touch a failed job', async () => {
    const before = job(failedJobId as number);
    await workerTick();
    expect(job(failedJobId as number)).toEqual(before);
  });
});
