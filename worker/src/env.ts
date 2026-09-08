/**
 * Worker bindings. `vars` come from wrangler.jsonc, secrets from
 * `wrangler secret put` (locally, from .dev.vars).
 *
 * Everything arrives as a string; parse once, at the edge, in `readConfig`.
 */
export interface Env {
  /** Supabase project REST base, e.g. https://xxxx.supabase.co */
  readonly SUPABASE_URL: string;
  /** SECRET. Bypasses RLS. Never exposed to the web app or the Android app. */
  readonly SUPABASE_SERVICE_ROLE_KEY: string;
  /** SECRET. Bearer token guarding /admin/*. Absent => /admin/* is disabled. */
  readonly ADMIN_TOKEN?: string;

  readonly WORKER_ID?: string;
  readonly JOB_BATCH_SIZE?: string;
  readonly JOB_MAX_BATCHES?: string;
  readonly HEARTBEAT_STALE_SECONDS?: string;
  readonly LOG_LEVEL?: string;
}

export interface Config {
  readonly supabaseUrl: string;
  readonly serviceRoleKey: string;
  readonly adminToken: string | null;
  readonly workerId: string;
  readonly batchSize: number;
  readonly maxBatches: number;
  readonly heartbeatStaleSeconds: number;
  readonly logLevel: LogLevelName;
}

export type LogLevelName = 'debug' | 'info' | 'warn' | 'error';

export class ConfigError extends Error {
  override readonly name = 'ConfigError';
}

function requiredVar(env: Env, key: 'SUPABASE_URL' | 'SUPABASE_SERVICE_ROLE_KEY'): string {
  const value = env[key];
  if (typeof value !== 'string' || value.length === 0) {
    // Names only. Never echo the value: one of these two is a service-role key.
    throw new ConfigError(`missing binding: ${key}`);
  }
  return value;
}

function intVar(raw: string | undefined, fallback: number, min: number, max: number): number {
  if (raw === undefined || raw === '') return fallback;
  const n = Number.parseInt(raw, 10);
  if (!Number.isFinite(n) || n < min || n > max) return fallback;
  return n;
}

function levelVar(raw: string | undefined): LogLevelName {
  return raw === 'debug' || raw === 'info' || raw === 'warn' || raw === 'error' ? raw : 'info';
}

export function readConfig(env: Env): Config {
  const adminToken = env.ADMIN_TOKEN;
  return {
    supabaseUrl: requiredVar(env, 'SUPABASE_URL').replace(/\/+$/, ''),
    serviceRoleKey: requiredVar(env, 'SUPABASE_SERVICE_ROLE_KEY'),
    adminToken: typeof adminToken === 'string' && adminToken.length > 0 ? adminToken : null,
    workerId: env.WORKER_ID && env.WORKER_ID.length > 0 ? env.WORKER_ID : 'unknown',
    batchSize: intVar(env.JOB_BATCH_SIZE, 20, 1, 200),
    maxBatches: intVar(env.JOB_MAX_BATCHES, 5, 1, 50),
    heartbeatStaleSeconds: intVar(env.HEARTBEAT_STALE_SECONDS, 900, 60, 86_400),
    logLevel: levelVar(env.LOG_LEVEL),
  };
}
