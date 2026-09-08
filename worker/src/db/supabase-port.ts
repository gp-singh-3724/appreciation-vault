/**
 * The only file in the worker that imports `@supabase/supabase-js` or the
 * generated `database.types.ts`. Everything else talks to `JobsPort`.
 *
 * Transport: PostgREST over plain HTTPS. Workers cannot open a TCP socket to
 * Postgres without Hyperdrive, so `pg` and `postgres.js` are not options here —
 * and would be the wrong shape anyway, since the worker writes no SQL.
 *
 * Auth: the service-role key, which bypasses RLS. It arrives as a wrangler
 * secret and exists nowhere else. The web app never sees it (TECH.md §6).
 */
import { createClient, type SupabaseClient } from '@supabase/supabase-js';
import type { Database } from './database.types';
import type {
  ClaimedJob,
  DeadlineCloseResult,
  HeartbeatResult,
  JobState,
  KeepaliveResult,
  NudgeResult,
  RevealResult,
  TzRecomputeResult,
  WorkerHealth,
} from './contract';
import { RpcShapeError } from './contract';
import type { ClaimRequest, CompleteRequest, FailRequest, JobsPort } from './port';

/**
 * The generated types are bound to this schema name. Changing it here without
 * regenerating types would compile and then 404 at runtime, so it is a constant,
 * not a var.
 */
const APP_SCHEMA = 'app' as const;

export type AppClient = SupabaseClient<Database, typeof APP_SCHEMA>;

export function createAppClient(supabaseUrl: string, serviceRoleKey: string): AppClient {
  return createClient<Database, typeof APP_SCHEMA>(supabaseUrl, serviceRoleKey, {
    db: { schema: APP_SCHEMA },
    auth: {
      persistSession: false,
      autoRefreshToken: false,
      detectSessionInUrl: false,
    },
    global: {
      headers: { 'x-client-info': 'appreciation-vault-worker' },
    },
  });
}

const iso = (d: Date): string => d.toISOString();

export class SupabaseJobsPort implements JobsPort {
  constructor(private readonly client: AppClient) {}

  async claimJobs(request: ClaimRequest): Promise<ClaimedJob[]> {
    const { data, error } = await this.client.rpc('claim_jobs', {
      p_worker_id: request.workerId,
      p_limit: request.limit,
      p_job_types: request.jobTypes === null ? null : [...request.jobTypes],
      p_now: iso(request.now),
    });
    if (error) throw error;
    const rows = asArray(data, 'claim_jobs');
    return rows.map((row) => {
      const r = asRecord(row, 'claim_jobs');
      return {
        job_id: str(r, 'job_id', 'claim_jobs'),
        job_type: str(r, 'job_type', 'claim_jobs'),
        dedupe_key: nullableStr(r, 'dedupe_key', 'claim_jobs'),
        run_at: str(r, 'run_at', 'claim_jobs'),
        not_after: nullableStr(r, 'not_after', 'claim_jobs'),
        attempts: num(r, 'attempts', 'claim_jobs'),
        // Deliberately unvalidated and untouched. Handlers pull the one ID they
        // need; nothing else ever reads it, and it is never logged.
        payload: r['payload'],
      };
    });
  }

  async completeJob(request: CompleteRequest): Promise<void> {
    const { error } = await this.client.rpc('complete_job', {
      p_job_id: request.jobId,
      p_worker_id: request.workerId,
      p_outcome: request.outcome,
    });
    if (error) throw error;
  }

  async failJob(request: FailRequest): Promise<JobState> {
    const { data, error } = await this.client.rpc('fail_job', {
      p_job_id: request.jobId,
      p_worker_id: request.workerId,
      p_error_code: request.errorCode,
    });
    if (error) throw error;
    if (typeof data !== 'string') throw new RpcShapeError('fail_job', 'expected a job state string');
    return data as JobState;
  }

  async revealCollection(collectionId: string, now: Date): Promise<RevealResult> {
    const { data, error } = await this.client.rpc('reveal_collection', {
      p_collection_id: collectionId,
      p_now: iso(now),
    });
    if (error) throw error;
    const r = asRecord(data, 'reveal_collection');
    return {
      already_revealed: bool(r, 'already_revealed', 'reveal_collection'),
      revealed_item_count: num(r, 'revealed_item_count', 'reveal_collection'),
      held_item_count: num(r, 'held_item_count', 'reveal_collection'),
      rejected_item_count: num(r, 'rejected_item_count', 'reveal_collection'),
    };
  }

  async sendCollectionNudge(collectionId: string, now: Date): Promise<NudgeResult> {
    const { data, error } = await this.client.rpc('send_collection_nudge', {
      p_collection_id: collectionId,
      p_now: iso(now),
    });
    if (error) throw error;
    const r = asRecord(data, 'send_collection_nudge');
    return {
      notified_count: num(r, 'notified_count', 'send_collection_nudge'),
      skipped: bool(r, 'skipped', 'send_collection_nudge'),
    };
  }

  async closeCollectionContributions(
    collectionId: string,
    now: Date,
  ): Promise<DeadlineCloseResult> {
    const { data, error } = await this.client.rpc('close_collection_contributions', {
      p_collection_id: collectionId,
      p_now: iso(now),
    });
    if (error) throw error;
    const r = asRecord(data, 'close_collection_contributions');
    return {
      changed: bool(r, 'changed', 'close_collection_contributions'),
      submitted_item_count: num(r, 'submitted_item_count', 'close_collection_contributions'),
      pending_moderation_count: num(
        r,
        'pending_moderation_count',
        'close_collection_contributions',
      ),
    };
  }

  async recomputeRevealInstants(now: Date): Promise<TzRecomputeResult> {
    const { data, error } = await this.client.rpc('recompute_reveal_instants', {
      p_now: iso(now),
    });
    if (error) throw error;
    const r = asRecord(data, 'recompute_reveal_instants');
    return {
      examined_count: num(r, 'examined_count', 'recompute_reveal_instants'),
      changed_count: num(r, 'changed_count', 'recompute_reveal_instants'),
      now_overdue_count: num(r, 'now_overdue_count', 'recompute_reveal_instants'),
    };
  }

  async recordHeartbeat(workerId: string, now: Date): Promise<HeartbeatResult> {
    const { data, error } = await this.client.rpc('record_heartbeat', {
      p_worker_id: workerId,
      p_now: iso(now),
    });
    if (error) throw error;
    const r = asRecord(data, 'record_heartbeat');
    return {
      beat_at: str(r, 'beat_at', 'record_heartbeat'),
      seconds_since_previous: nullableNum(r, 'seconds_since_previous', 'record_heartbeat'),
    };
  }

  async keepalivePing(now: Date): Promise<KeepaliveResult> {
    const { data, error } = await this.client.rpc('keepalive_ping', { p_now: iso(now) });
    if (error) throw error;
    const r = asRecord(data, 'keepalive_ping');
    return { pinged_at: str(r, 'pinged_at', 'keepalive_ping') };
  }

  async workerHealth(now: Date): Promise<WorkerHealth> {
    const { data, error } = await this.client.rpc('worker_health', { p_now: iso(now) });
    if (error) throw error;
    const r = asRecord(data, 'worker_health');
    return {
      last_heartbeat_at: nullableStr(r, 'last_heartbeat_at', 'worker_health'),
      heartbeat_age_seconds: nullableNum(r, 'heartbeat_age_seconds', 'worker_health'),
      pending_count: num(r, 'pending_count', 'worker_health'),
      running_count: num(r, 'running_count', 'worker_health'),
      overdue_count: num(r, 'overdue_count', 'worker_health'),
      needs_attention_count: num(r, 'needs_attention_count', 'worker_health'),
    };
  }
}

// ── shape checks ──────────────────────────────────────────────────────────────
// These parse `unknown` into the contract types. They exist so that a schema
// change surfaces as a named, content-free error rather than as `undefined`
// silently flowing into a reveal decision. None of them ever include the
// offending value in the message (TECH.md §6).

type Row = Record<string, unknown>;

function asArray(value: unknown, rpc: string): unknown[] {
  if (value === null) return [];
  if (!Array.isArray(value)) throw new RpcShapeError(rpc, 'expected an array of rows');
  return value;
}

function asRecord(value: unknown, rpc: string): Row {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    throw new RpcShapeError(rpc, 'expected a single object');
  }
  return value as Row;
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

function bool(row: Row, key: string, rpc: string): boolean {
  const v = row[key];
  if (typeof v !== 'boolean') throw new RpcShapeError(rpc, `field ${key} is not a boolean`);
  return v;
}
