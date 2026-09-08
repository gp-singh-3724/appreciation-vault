/**
 * The seam between the job handlers and Postgres.
 *
 * Handlers depend on this interface, never on `@supabase/supabase-js`. That is
 * what makes the reveal path testable against a fake clock and a fake port with
 * no network, no container, and no Docker — which matters because Docker is not
 * always running on this machine and because TECH.md §7.1 says this component
 * "deserves more test coverage than any other part of the system."
 *
 * `supabase-port.ts` holds the only implementation. It is also the only file
 * that touches the generated `database.types.ts`, so a schema regeneration can
 * break exactly one file.
 */
import type {
  ClaimedJob,
  DeadlineCloseResult,
  HeartbeatResult,
  JobOutcomeKind,
  JobState,
  KeepaliveResult,
  NudgeResult,
  RevealResult,
  TzRecomputeResult,
  WorkerHealth,
} from './contract';

export interface ClaimRequest {
  readonly workerId: string;
  readonly limit: number;
  /** Restrict the lease to these job types. `null` claims anything due. */
  readonly jobTypes: readonly string[] | null;
  readonly now: Date;
}

export interface CompleteRequest {
  readonly jobId: string;
  readonly workerId: string;
  readonly outcome: JobOutcomeKind;
}

export interface FailRequest {
  readonly jobId: string;
  readonly workerId: string;
  /**
   * A short, non-content error code. Never a message, never a payload echo
   * (TECH.md §6) — the value is written to a database column and read back by
   * humans triaging the queue.
   */
  readonly errorCode: string;
}

export interface JobsPort {
  claimJobs(request: ClaimRequest): Promise<ClaimedJob[]>;
  /** Idempotent: completing an already-completed lease is not an error. */
  completeJob(request: CompleteRequest): Promise<void>;
  /** Returns the state the job landed in — `pending` means it will be retried. */
  failJob(request: FailRequest): Promise<JobState>;

  revealCollection(collectionId: string, now: Date): Promise<RevealResult>;
  sendCollectionNudge(collectionId: string, now: Date): Promise<NudgeResult>;
  closeCollectionContributions(collectionId: string, now: Date): Promise<DeadlineCloseResult>;
  recomputeRevealInstants(now: Date): Promise<TzRecomputeResult>;
  recordHeartbeat(workerId: string, now: Date): Promise<HeartbeatResult>;
  keepalivePing(now: Date): Promise<KeepaliveResult>;
  workerHealth(now: Date): Promise<WorkerHealth>;
}
