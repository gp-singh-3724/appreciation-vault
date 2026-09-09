/**
 * The scheduler path that actually reaches the database.
 *
 * WHY THIS FILE EXISTS
 * --------------------
 * `SupabaseJobsPort` was written against an API that does not exist. It calls
 * `reveal_collection`, `send_collection_nudge`, `close_collection_contributions`,
 * `keepalive_ping` and `worker_health` — none of which are defined under any
 * schema — and passes `p_worker_id` to `record_heartbeat` (which takes `p_name`)
 * and arguments to `recompute_reveal_instants` (which takes none).
 *
 * On top of that, every scheduler function lives in schema `app`, which is NOT
 * exposed to PostgREST. Even the correctly-named calls returned
 * `PGRST106 Invalid schema: app`.
 *
 * The worker's 231 unit tests passed throughout, because they mock the port.
 * Mocked tests validate the mock, not the contract.
 *
 * Net effect before migration 0007: the reveal scheduler could not have fired a
 * single reveal. TECH.md §7.1 calls it the highest-consequence component in the
 * system — a mistimed reveal ruins a birthday for the organiser who paid, the
 * contributors who wrote and the recipient, and there is no second chance.
 *
 * HOW THE SCHEDULER ACTUALLY WORKS
 * --------------------------------
 * `app.tick` claims due jobs with FOR UPDATE SKIP LOCKED, dispatches each through
 * `app.run_job`, reaps expired leases and records the heartbeat — all in one
 * call. So the worker-facing API is ONE function, not ten. Migration 0007
 * exposes exactly that as `public.scheduler_tick`, granted to service_role only,
 * rather than exposing schema `app` wholesale: `app` also holds `stamp`,
 * `current_person_id` and the sealing helpers, none of which may ever be
 * reachable over HTTP.
 */

export interface TickJobResult {
  job_id: number;
  job_type: string;
  handled: boolean;
  result: unknown;
}

export interface TickOutcome {
  worker: string;
  ok: number;
  failed: number;
  results: TickJobResult[];
}

export interface SchedulerHealth {
  last_heartbeat_at: string | null;
  due_now: number;
  overdue: number;
  held_for_human: number;
  claimed: number;
}

export interface SchedulerRpc {
  rpc(fn: string, args: Record<string, unknown>): Promise<{ data: unknown; error: unknown }>;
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
  const r = data as TickOutcome;
  if (!r || typeof r.ok !== 'number' || typeof r.failed !== 'number') {
    throw new Error('scheduler_tick returned an unexpected shape');
  }
  return r;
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
  return data as SchedulerHealth;
}
