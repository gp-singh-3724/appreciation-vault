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
} from '../src/db/contract';
import type { ClaimRequest, CompleteRequest, FailRequest, JobsPort } from '../src/db/port';
import { fakeClock, type FakeClock } from '../src/clock';
import { nullLogger } from '../src/log';
import type { JobContext } from '../src/jobs/types';

export interface FakePortOptions {
  reveal?: Partial<RevealResult> | (() => Promise<RevealResult>);
  claimBatches?: ClaimedJob[][];
}

/**
 * An in-memory `JobsPort`. Records what the worker asked the database to do, so
 * a test can assert the thing that actually matters — that a reveal was, or was
 * NOT, attempted — with no Docker, no Supabase, and no network.
 */
export class FakePort implements JobsPort {
  readonly revealCalls: Array<{ collectionId: string; now: Date }> = [];
  readonly closeCalls: Array<{ collectionId: string; now: Date }> = [];
  readonly completed: CompleteRequest[] = [];
  readonly failed: FailRequest[] = [];
  readonly claims: ClaimRequest[] = [];

  revealResult: RevealResult = {
    already_revealed: false,
    revealed_item_count: 3,
    held_item_count: 0,
    rejected_item_count: 0,
  };
  revealError: Error | null = null;
  health: WorkerHealth = {
    last_heartbeat_at: null,
    heartbeat_age_seconds: 0,
    pending_count: 0,
    running_count: 0,
    overdue_count: 0,
    needs_attention_count: 0,
  };

  private batches: ClaimedJob[][];

  constructor(options: FakePortOptions = {}) {
    this.batches = options.claimBatches ? [...options.claimBatches] : [];
    if (options.reveal && typeof options.reveal === 'object') {
      this.revealResult = { ...this.revealResult, ...options.reveal };
    }
  }

  async claimJobs(request: ClaimRequest): Promise<ClaimedJob[]> {
    this.claims.push(request);
    return this.batches.shift() ?? [];
  }

  async completeJob(request: CompleteRequest): Promise<void> {
    this.completed.push(request);
  }

  async failJob(request: FailRequest): Promise<JobState> {
    this.failed.push(request);
    return 'pending';
  }

  async revealCollection(collectionId: string, now: Date): Promise<RevealResult> {
    this.revealCalls.push({ collectionId, now });
    if (this.revealError) throw this.revealError;
    return this.revealResult;
  }

  async sendCollectionNudge(): Promise<NudgeResult> {
    return { notified_count: 0, skipped: false };
  }

  async closeCollectionContributions(collectionId: string, now: Date): Promise<DeadlineCloseResult> {
    this.closeCalls.push({ collectionId, now });
    return { changed: true, submitted_item_count: 0, pending_moderation_count: 0 };
  }

  async recomputeRevealInstants(): Promise<TzRecomputeResult> {
    return { examined_count: 0, changed_count: 0, now_overdue_count: 0 };
  }

  async recordHeartbeat(): Promise<HeartbeatResult> {
    return { beat_at: new Date(0).toISOString(), seconds_since_previous: null };
  }

  async keepalivePing(): Promise<KeepaliveResult> {
    return { pinged_at: new Date(0).toISOString() };
  }

  async workerHealth(): Promise<WorkerHealth> {
    return this.health;
  }
}

export function testContext(
  now: string,
  port: FakePort = new FakePort(),
): { ctx: JobContext; clock: FakeClock; port: FakePort } {
  const clock = fakeClock(now);
  return {
    port,
    clock,
    ctx: { db: port, clock, log: nullLogger, workerId: 'test' },
  };
}

export function revealJobRow(overrides: Partial<ClaimedJob> = {}): ClaimedJob {
  return {
    job_id: '11111111-1111-4111-8111-111111111111',
    job_type: 'reveal',
    dedupe_key: 'reveal:22222222-2222-4222-8222-222222222222',
    run_at: RUN_AT,
    not_after: NOT_AFTER,
    attempts: 0,
    payload: { collection_id: COLLECTION_ID },
    ...overrides,
  };
}

// A birthday reveal for a recipient in Asia/Kolkata (UTC+05:30) on 2026-11-14.
export const COLLECTION_ID = '22222222-2222-4222-8222-222222222222';
/** 09:00 local. */
export const RUN_AT = '2026-11-14T03:30:00.000Z';
/**
 * End of the recipient's local day — TECH.md §7.1 rule 3.
 * 2026-11-14T23:59:59.999+05:30.
 */
export const NOT_AFTER = '2026-11-14T18:29:59.999Z';
/** 23:50 local: late, but still the birthday. */
export const LATE_BUT_SAME_DAY = '2026-11-14T18:20:00.000Z';
/** 00:10 the next local day: the wrong day. */
export const WRONG_DAY = '2026-11-14T18:40:00.000Z';
