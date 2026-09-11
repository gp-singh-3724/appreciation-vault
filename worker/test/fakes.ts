/**
 * In-memory stand-ins for the worker's two external dependencies: the
 * scheduler RPC surface and the network. No Docker, no Supabase, no network.
 *
 * WHAT THE FAKE RPC DOES ON PURPOSE
 * ---------------------------------
 * It answers exactly the two functions migration 0007 exposes —
 * `scheduler_tick` and `scheduler_health` — and answers EVERYTHING ELSE with
 * the PostgREST error a missing function actually produces (PGRST202, "Could
 * not find the function ... in the schema cache"). That is the regression
 * guard for the bug this suite replaced: the previous port called five RPCs
 * that did not exist and its fake happily implemented all of them, so 231
 * tests stayed green while the deployed worker could not fire a reveal.
 *
 * The response shapes here are the shapes `app.tick` and `scheduler_health`
 * build in SQL (0004, 0007). `rpc-contract.test.ts` checks them against the
 * real stack in CI's database job; this file must be kept in step with it.
 */
import { fakeClock, type FakeClock } from '../src/clock';
import type { Deps, DepsFactory } from '../src/handlers';
import type { SchedulerRpc } from '../src/db/scheduler-tick';
import type { Env } from '../src/env';

export type RpcCall = { fn: string; args: Record<string, unknown> };

/** The wire shape of one `results[]` entry, as `app.run_job` builds it. */
export interface TickResultRow {
  job_id: number;
  job_type?: string;
  handled?: boolean;
  held?: boolean;
  reason?: string;
  result?: unknown;
}

/** The wire shape of `scheduler_tick()`. */
export function tickRow(overrides: Partial<Record<string, unknown>> = {}): Record<string, unknown> {
  return { worker: 'test', ok: 0, failed: 0, results: [], ...overrides };
}

/** The wire shape of `scheduler_health()`. */
export function healthRow(overrides: Partial<Record<string, unknown>> = {}): Record<string, unknown> {
  return {
    last_heartbeat_at: null,
    due_now: 0,
    overdue: 0,
    held_for_human: 0,
    claimed: 0,
    failed: 0,
    ...overrides,
  };
}

/** What PostgREST returns when the function is not in the exposed schema. */
export function noSuchFunction(fn: string): Record<string, unknown> {
  return {
    code: 'PGRST202',
    message: `Could not find the function public.${fn} in the schema cache`,
    details: `Searched for the function public.${fn}, but no matches were found in the schema cache.`,
    hint: null,
  };
}

export class FakeSchedulerRpc implements SchedulerRpc {
  readonly calls: RpcCall[] = [];

  /**
   * Responses for successive `scheduler_tick` calls. The last one repeats, so a
   * single entry is "always this". An `Error` entry is thrown as a transport
   * failure; a plain object with a `code` is returned as a PostgREST error.
   */
  ticks: Array<Record<string, unknown> | Error> = [tickRow()];
  health: Record<string, unknown> | Error = healthRow();

  async rpc(fn: string, args: Record<string, unknown>): Promise<{ data: unknown; error: unknown }> {
    this.calls.push({ fn, args });
    switch (fn) {
      case 'scheduler_tick': {
        const next = this.ticks.length > 1 ? this.ticks.shift() : this.ticks[0];
        return answer(next ?? tickRow());
      }
      case 'scheduler_health':
        return answer(this.health);
      default:
        return { data: null, error: noSuchFunction(fn) };
    }
  }

  callsTo(fn: string): RpcCall[] {
    return this.calls.filter((c) => c.fn === fn);
  }
}

function answer(value: Record<string, unknown> | Error): { data: unknown; error: unknown } {
  if (value instanceof Error) throw value;
  if ('code' in value && 'message' in value) return { data: null, error: value };
  return { data: value, error: null };
}

// ── environment ───────────────────────────────────────────────────────────────

export const ADMIN_TOKEN = 'admin-token-for-tests';

export function testEnv(overrides: Partial<Env> = {}): Env {
  return {
    SUPABASE_URL: 'http://supabase.test',
    SUPABASE_SERVICE_ROLE_KEY: 'service-role-key-for-tests',
    ADMIN_TOKEN,
    WORKER_ID: 'test',
    JOB_BATCH_SIZE: '2',
    JOB_MAX_BATCHES: '3',
    HEARTBEAT_STALE_SECONDS: '900',
    LOG_LEVEL: 'debug',
    ...overrides,
  };
}

export interface Harness {
  rpc: FakeSchedulerRpc;
  clock: FakeClock;
  lines: string[];
  fetches: string[];
  /** What the fake network answers the keepalive with. `null` = throw. */
  authStatus: number | null;
  deps: DepsFactory;
}

/** A fixed instant, so heartbeat ages are arithmetic rather than luck. */
export const NOW = '2026-11-14T03:30:00.000Z';

export function harness(now: string = NOW): Harness {
  const rpc = new FakeSchedulerRpc();
  const clock = fakeClock(now);
  const lines: string[] = [];
  const fetches: string[] = [];
  const h: Harness = {
    rpc,
    clock,
    lines,
    fetches,
    authStatus: 200,
    deps: (): Deps => ({
      rpc,
      clock,
      sink: (line) => lines.push(line),
      fetch: async (input) => {
        fetches.push(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url);
        if (h.authStatus === null) throw new TypeError('fetch failed');
        return new Response('{}', { status: h.authStatus });
      },
    }),
  };
  return h;
}

/** ISO instant `seconds` before `now`. */
export function secondsAgo(now: string, seconds: number): string {
  return new Date(new Date(now).getTime() - seconds * 1000).toISOString();
}

export function events(lines: string[]): string[] {
  return lines.map((l) => (JSON.parse(l) as { event: string }).event);
}

export function record(lines: string[], event: string): Record<string, unknown> | undefined {
  return lines
    .map((l) => JSON.parse(l) as Record<string, unknown>)
    .find((r) => r['event'] === event);
}
