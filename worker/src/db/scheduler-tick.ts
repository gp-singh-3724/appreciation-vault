/**
 * The scheduler path that actually reaches the database.
 *
 * WHY THIS FILE EXISTS
 * --------------------
 * The worker originally shipped a ten-method `JobsPort` whose implementation
 * called `reveal_collection`, `send_collection_nudge`,
 * `close_collection_contributions`, `keepalive_ping` and `worker_health` — none
 * of which are defined under any schema — and passed `p_worker_id` to
 * `record_heartbeat` (which takes `p_name`) and arguments to
 * `recompute_reveal_instants` (which takes none).
 *
 * On top of that, every scheduler function lives in schema `app`, which is NOT
 * exposed to PostgREST (supabase/config.toml, `[api].schemas`). Even the
 * correctly-named calls returned `PGRST106 Invalid schema: app`.
 *
 * The worker's unit tests passed throughout, because they mocked the port.
 * Mocked tests validate the mock, not the contract. That port, its job
 * handlers and the tests that only ever exercised them are gone; this file and
 * `rpc-contract.test.ts` (run against the live stack in CI) are what replaced
 * them.
 *
 * HOW THE SCHEDULER ACTUALLY WORKS
 * --------------------------------
 * `app.tick` claims due jobs with FOR UPDATE SKIP LOCKED, dispatches each through
 * `app.run_job` (which enforces TECH.md §7.1 rule 3 — a job past `not_after` is
 * held for a human, never fired), reaps expired leases and records the
 * heartbeat — all in one call. So the worker-facing API is ONE function, not
 * ten. Migration 0007 exposes exactly that as `public.scheduler_tick`, granted
 * to service_role only, rather than exposing schema `app` wholesale: `app` also
 * holds `stamp`, `current_person_id` and the sealing helpers, none of which may
 * ever be reachable over HTTP.
 *
 * Every timestamp crosses the wire as an ISO-8601 string. `results[].result` is
 * an opaque per-job blob and is NEVER logged (TECH.md §6): only the scalar
 * counts derived from it are.
 */

/** One entry of `scheduler_tick().results`, as `app.run_job` builds it. */
export interface TickJobResult {
  readonly job_id: number;
  /** Absent when the job was held past `not_after`. */
  readonly job_type?: string;
  /** True when the database ran it itself; false means "for an external worker". */
  readonly handled?: boolean;
  /** True when `run_job` refused to fire it (TECH.md §7.1 rule 3). */
  readonly held?: boolean;
  /** A literal such as `past_not_after`. Never content. */
  readonly reason?: string;
  /** Opaque. Never logged. */
  readonly result?: unknown;
}

export interface TickOutcome {
  readonly worker: string;
  readonly ok: number;
  readonly failed: number;
  readonly results: readonly TickJobResult[];
}

export interface SchedulerHealth {
  readonly last_heartbeat_at: string | null;
  readonly due_now: number;
  readonly overdue: number;
  /** `needs_attention` rows. Any value above zero is a page. */
  readonly held_for_human: number;
  readonly claimed: number;
  /**
   * `failed` rows — jobs that exhausted `max_attempts`. A reveal that lands here
   * is silently lost unless something surfaces it, which is why it is part of
   * this payload even though migration 0007's `scheduler_health` does not
   * report it yet: `null` means the RPC did not say, and /health/reveal answers
   * `degraded` with a 503 — a blind probe is not an ok probe. The parser stays
   * lenient (null, not a shape error) so that the liveness probe and the
   * five-minute heartbeat trigger keep working while the count is missing; the
   * live contract test requires the field, so CI is red until SQL reports it.
   */
  readonly failed: number | null;
}

/**
 * The seam. `client.ts` implements it over supabase-js; tests implement it in
 * memory. Deliberately shaped like supabase-js's `rpc()` so that the production
 * adapter is one line and cannot hide a renamed function.
 */
export interface SchedulerRpc {
  rpc(fn: string, args: Record<string, unknown>): Promise<{ data: unknown; error: unknown }>;
}

/** Raised when an RPC returns something the contract above does not describe. */
export class RpcShapeError extends Error {
  override readonly name = 'RpcShapeError';
  constructor(rpc: string, reason: string) {
    // Names and reasons only — never the offending value.
    super(`rpc ${rpc} returned an unexpected shape: ${reason}`);
  }
}

/** Claim, run and settle every due job. Idempotent: each job is a guarded state
 *  transition, so a replay is a no-op that reports success. */
export async function schedulerTick(
  client: SchedulerRpc,
  workerId: string,
  limit = 20,
): Promise<TickOutcome> {
  const { data, error } = await client.rpc('scheduler_tick', {
    p_worker: workerId,
    p_limit: limit,
  });
  if (error) throw error;
  const r = asRecord(data, 'scheduler_tick');
  const results = r['results'];
  if (results !== undefined && !Array.isArray(results)) {
    throw new RpcShapeError('scheduler_tick', 'field results is not an array');
  }
  return {
    worker: str(r, 'worker', 'scheduler_tick'),
    ok: num(r, 'ok', 'scheduler_tick'),
    failed: num(r, 'failed', 'scheduler_tick'),
    results: (results ?? []).map((row) => asJobResult(row)),
  };
}

/**
 * Health for alerting. TECH.md §7.1 requires this to be watched SEPARATELY from
 * every other job type, and specifically requires a heartbeat: a dead worker
 * produces a perfectly clean error rate, so absence of failures is not health.
 * `last_heartbeat_at` going stale is the only signal that distinguishes
 * "nothing went wrong" from "nothing ran".
 *
 * `held_for_human` above zero means a reveal passed its not_after — the end of
 * the recipient's local day — and was deliberately NOT fired, because arriving
 * on the wrong day is worse than not arriving. That needs a person within the
 * hour, not a retry.
 */
export async function schedulerHealth(client: SchedulerRpc): Promise<SchedulerHealth> {
  const { data, error } = await client.rpc('scheduler_health', {});
  if (error) throw error;
  const r = asRecord(data, 'scheduler_health');
  return {
    last_heartbeat_at: nullableStr(r, 'last_heartbeat_at', 'scheduler_health'),
    due_now: num(r, 'due_now', 'scheduler_health'),
    overdue: num(r, 'overdue', 'scheduler_health'),
    held_for_human: num(r, 'held_for_human', 'scheduler_health'),
    claimed: num(r, 'claimed', 'scheduler_health'),
    // Optional on purpose: see the interface. A present-but-wrong value is
    // still a shape error, so a future RPC cannot report "0" as a string.
    failed: 'failed' in r ? nullableNum(r, 'failed', 'scheduler_health') : null,
  };
}

/** Scalar roll-up of a tick, safe to log. */
export function summariseTick(outcome: TickOutcome): {
  ok: number;
  failed: number;
  handled: number;
  held: number;
  unhandled: number;
} {
  let handled = 0;
  let held = 0;
  let unhandled = 0;
  for (const r of outcome.results) {
    if (r.held === true) held += 1;
    else if (r.handled === true) handled += 1;
    else unhandled += 1;
  }
  return { ok: outcome.ok, failed: outcome.failed, handled, held, unhandled };
}

// ── shape checks ──────────────────────────────────────────────────────────────
// These parse `unknown` into the contract types. They exist so that a schema
// change surfaces as a named, content-free error rather than as `undefined`
// silently flowing into a health verdict. None of them ever include the
// offending value in the message (TECH.md §6).

type Row = Record<string, unknown>;

function asRecord(value: unknown, rpc: string): Row {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    throw new RpcShapeError(rpc, 'expected a single object');
  }
  return value as Row;
}

function asJobResult(value: unknown): TickJobResult {
  const r = asRecord(value, 'scheduler_tick');
  const out: {
    job_id: number;
    job_type?: string;
    handled?: boolean;
    held?: boolean;
    reason?: string;
    result?: unknown;
  } = { job_id: num(r, 'job_id', 'scheduler_tick') };
  if (typeof r['job_type'] === 'string') out.job_type = r['job_type'];
  if (typeof r['handled'] === 'boolean') out.handled = r['handled'];
  if (typeof r['held'] === 'boolean') out.held = r['held'];
  if (typeof r['reason'] === 'string') out.reason = r['reason'];
  if ('result' in r) out.result = r['result'];
  return out;
}

function str(row: Row, key: string, rpc: string): string {
  const v = row[key];
  if (typeof v !== 'string') throw new RpcShapeError(rpc, `field ${key} is not a string`);
  return v;
}

function nullableStr(row: Row, key: string, rpc: string): string | null {
  const v = row[key];
  if (v === null || v === undefined) return null;
  if (typeof v !== 'string') throw new RpcShapeError(rpc, `field ${key} is not a string or null`);
  return v;
}

function num(row: Row, key: string, rpc: string): number {
  const v = row[key];
  if (typeof v !== 'number' || !Number.isFinite(v)) {
    throw new RpcShapeError(rpc, `field ${key} is not a finite number`);
  }
  return v;
}

function nullableNum(row: Row, key: string, rpc: string): number | null {
  const v = row[key];
  if (v === null || v === undefined) return null;
  if (typeof v !== 'number' || !Number.isFinite(v)) {
    throw new RpcShapeError(rpc, `field ${key} is not a finite number or null`);
  }
  return v;
}
