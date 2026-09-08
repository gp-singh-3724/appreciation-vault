/**
 * The worker/schema contract.
 *
 * The worker writes NO SQL. Every state change is a Postgres function in the
 * `app` schema, invoked over PostgREST. That is not a style preference:
 *
 *   TECH.md §7.1 rule 1 — "Every job is a state transition guarded by a WHERE
 *   clause, not an action. If the transition already happened, the job succeeds
 *   having done nothing. Idempotency comes from the guard, not from the worker
 *   being careful."
 *
 * A guard is only trustworthy inside the transaction that performs the update,
 * so the guard has to live in the function. The worker's job is to decide *what*
 * to call, *when*, and what to do when it is late — nothing else.
 *
 * ── Ownership ─────────────────────────────────────────────────────────────────
 * `app.claim_jobs` is named by the build plan and defined by the schema agent.
 * The other nine are this file's proposal for the same boundary; they are the
 * minimum needed to run the six job types without writing SQL here. If the
 * schema lands different names or argument shapes, the fix is confined to
 * `supabase-port.ts` plus the corresponding type below.
 *
 * Every timestamp crosses the wire as an ISO-8601 string in UTC.
 * Every payload carries IDs only (FEATURES.md §3, `ScheduledJob`).
 */

/** Value of `scheduled_jobs.state` after the worker reports an outcome. */
export type JobState =
  | 'pending'
  | 'running'
  | 'done'
  | 'failed'
  | 'needs_attention'
  | 'expired';

/** What the worker tells the database it did. */
export type JobOutcomeKind =
  | 'done'
  /** The guard matched nothing: the transition had already happened. Success. */
  | 'noop'
  /** TECH.md §7.1 rule 3 — past `not_after`. Held, and a human is paged. */
  | 'needs_attention'
  /** Past `not_after`, but lateness is harmless for this job type. Dropped. */
  | 'expired';

/** `app.claim_jobs` — one row per job leased to this worker. */
export interface ClaimedJob {
  readonly job_id: string;
  readonly job_type: string;
  readonly dedupe_key: string | null;
  readonly run_at: string;
  /**
   * End of the window in which running this job is still correct.
   *
   * A rule for the schema, since nothing else states it: **`deadline_close` rows
   * must carry NULL here.** Closing a collection late only stops accepting new
   * writes, but never closing it strands the collection in `collecting` — the
   * organizer's moderation window (FEATURES.md §4.6) never opens, and the reveal
   * then fires against unmoderated items. A non-null value on such a row would
   * also let the database's own past-`not_after` sweep hold it for a human,
   * which is the wrong outcome for a job that should simply happen, late.
   *
   * The worker does not rely on the schema getting that right: `deadline_close`
   * is declared `run_anyway` (jobs/types.ts), so a row that does arrive with a
   * deadline still closes, with a `job.late` warn.
   */
  readonly not_after: string | null;
  readonly attempts: number;
  /** IDs only. NEVER logged, NEVER stringified into an error. */
  readonly payload: unknown;
}

/** `app.reveal_collection` */
export interface RevealResult {
  /** True when the guard matched nothing — the collection was already revealed. */
  readonly already_revealed: boolean;
  readonly revealed_item_count: number;
  /**
   * Items still `pending` moderation at reveal time.
   *
   * TECH.md §7.1 rule 4 — incomplete moderation must never block a reveal.
   * A non-zero count is a notification to the organizer, never a failure.
   */
  readonly held_item_count: number;
  readonly rejected_item_count: number;
}

/** `app.send_collection_nudge` */
export interface NudgeResult {
  readonly notified_count: number;
  /** True when the collection had already moved past `collecting`. */
  readonly skipped: boolean;
}

/** `app.close_collection_contributions` */
export interface DeadlineCloseResult {
  /** False when the collection was not in `collecting` — already closed. */
  readonly changed: boolean;
  readonly submitted_item_count: number;
  readonly pending_moderation_count: number;
}

/**
 * `app.recompute_reveal_instants`
 *
 * TECH.md §7.1 rule 2 — reveal intent is `(local_date, local_time, timezone)`
 * and the instant is derived nightly, because governments change DST rules with
 * weeks of notice and a frozen instant then fires on the wrong local day.
 */
export interface TzRecomputeResult {
  readonly examined_count: number;
  readonly changed_count: number;
  /** Scheduled reveals whose recomputed instant is already in the past. */
  readonly now_overdue_count: number;
}

/** `app.record_heartbeat` */
export interface HeartbeatResult {
  readonly beat_at: string;
  /** Gap since the previous successful beat. The signal a dead worker produces. */
  readonly seconds_since_previous: number | null;
}

/** `app.keepalive_ping` — TECH.md §7.0 gotcha 1. */
export interface KeepaliveResult {
  readonly pinged_at: string;
}

/** `app.worker_health` — everything /health needs, in one round trip. */
export interface WorkerHealth {
  readonly last_heartbeat_at: string | null;
  readonly heartbeat_age_seconds: number | null;
  readonly pending_count: number;
  readonly running_count: number;
  /** `run_at` in the past and still not done. */
  readonly overdue_count: number;
  /** TECH.md §7.1 rule 3 landed here. Any value above zero is a page. */
  readonly needs_attention_count: number;
}

/** Raised when an RPC returns something the contract above does not describe. */
export class RpcShapeError extends Error {
  override readonly name = 'RpcShapeError';
  constructor(rpc: string, reason: string) {
    // Names and reasons only — never the offending value.
    super(`rpc ${rpc} returned an unexpected shape: ${reason}`);
  }
}
