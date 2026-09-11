/**
 * Plumbing for the tests that run against a real local Supabase stack
 * (`src/db/rpc-contract.test.ts`). Nothing here is used by the in-memory suite.
 *
 * Three things a live scenario needs that PostgREST cannot provide:
 *
 *  1. An `authenticated` JWT for a person who exists. `public.create_collection`
 *     and `public.schedule_reveal` resolve the caller through
 *     `app.current_person_id()` → `auth.uid()`, so the service-role key —
 *     which has no `sub` — cannot call them. The local stack signs every token
 *     with one well-known secret; `mintUserJwt` signs one the same way, after
 *     `assertJwtSecret` has proved the secret is right by re-signing the
 *     service-role key itself.
 *
 *  2. A way to move the clock. `app.run_job` and `app.sweep_not_after` compare
 *     `not_after` to `clock_timestamp()`, which no test can inject; the only
 *     way to put a job "past the end of the recipient's local day" without
 *     waiting for midnight in Kolkata is to move `not_after`. Schema `app` is
 *     not exposed over HTTP — on purpose (0007) — so that one UPDATE goes
 *     through `psql`. Everything the test then ASSERTS goes through the
 *     worker's own surface.
 *
 *  3. Determinism against pg_cron. 0008 §7 keeps `appreciation-vault-tick`
 *     running `app.tick` every minute inside the database, which is correct in
 *     production and a race in a test that wants to know which tick ran a job.
 *     `pauseDatabasePoller` switches that one cron job off for the duration and
 *     `resume` switches it back.
 */
import { execFileSync } from 'node:child_process';

// The local stack's JWT secret. Not a secret: it is the one every `supabase
// start` uses, and the demo anon/service keys in every Supabase README are
// signed with it.
export const LOCAL_JWT_SECRET = 'super-secret-jwt-token-with-at-least-32-characters-long';

/** Where `supabase start` puts Postgres. CI passes the real one via env. */
export const LOCAL_DB_URL = 'postgresql://postgres:postgres@127.0.0.1:54322/postgres';

// ── psql ──────────────────────────────────────────────────────────────────────

export class LiveStackError extends Error {
  override readonly name = 'LiveStackError';
}

/**
 * Run one statement and return its rows, `|`-separated, header-less. Throws on
 * any SQL error (ON_ERROR_STOP) and on a missing psql binary, because a fixture
 * that silently did not happen is a green test that proves nothing.
 */
export function sql(dbUrl: string, statement: string): string[] {
  let out: string;
  try {
    out = execFileSync(
      'psql',
      [dbUrl, '-X', '-q', '-A', '-t', '-v', 'ON_ERROR_STOP=1', '-c', statement],
      { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], timeout: 30_000 },
    );
  } catch (error) {
    const e = error as { code?: string; stderr?: string; message?: string };
    if (e.code === 'ENOENT') {
      throw new LiveStackError(
        'psql is not on PATH. The live scheduler scenario stages fixtures through it ' +
          '(CI installs postgresql-client before this step; locally `make db-test` needs it too).',
      );
    }
    throw new LiveStackError(`psql failed: ${(e.stderr ?? e.message ?? '').trim()}`);
  }
  return out
    .split('\n')
    .map((l) => l.trim())
    .filter((l) => l.length > 0);
}

/** First column of the first row, or throw. */
export function scalar(dbUrl: string, statement: string): string {
  const rows = sql(dbUrl, statement);
  const first = rows[0];
  if (first === undefined) throw new LiveStackError(`no rows from: ${statement}`);
  return first.split('|')[0] ?? '';
}

// ── pg_cron ───────────────────────────────────────────────────────────────────

export interface PausedPoller {
  resume(): void;
}

/**
 * Switch the database's own poller off while a scenario runs, so that the only
 * `app.tick` that runs is the one the test calls. A stack without pg_cron has
 * nothing to pause; that is fine.
 */
export function pauseDatabasePoller(dbUrl: string): PausedPoller {
  const hasCron = scalar(dbUrl, "select count(*) from pg_extension where extname = 'pg_cron'");
  if (hasCron !== '1') return { resume: () => undefined };
  // cron.job is SELECT-only for the postgres role; cron.alter_job is the
  // sanctioned way and checks that the caller owns the job (0004 §6 scheduled
  // it as postgres, so it does).
  const rows = sql(dbUrl, "select jobid from cron.job where jobname = 'appreciation-vault-tick'");
  const jobId = rows[0];
  if (jobId === undefined) return { resume: () => undefined };
  sql(dbUrl, `select cron.alter_job(${jobId}, active := false)`);
  return {
    resume: () => sql(dbUrl, `select cron.alter_job(${jobId}, active := true)`),
  };
}

// ── JWT ───────────────────────────────────────────────────────────────────────

const encoder = new TextEncoder();

function b64url(bytes: Uint8Array): string {
  let bin = '';
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

async function hmac(secret: string, data: string): Promise<string> {
  const key = await crypto.subtle.importKey(
    'raw',
    encoder.encode(secret),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign'],
  );
  return b64url(new Uint8Array(await crypto.subtle.sign('HMAC', key, encoder.encode(data))));
}

/**
 * Prove `secret` is the one the stack signs with, by re-signing an existing
 * token from it. A wrong secret would otherwise surface as a 401 from
 * PostgREST three steps later, which looks like an RLS bug.
 */
export async function assertJwtSecret(secret: string, knownGoodToken: string): Promise<void> {
  const [header, payload, signature] = knownGoodToken.split('.');
  if (header === undefined || payload === undefined || signature === undefined) {
    throw new LiveStackError('the service-role key is not a JWT');
  }
  if ((await hmac(secret, `${header}.${payload}`)) !== signature) {
    throw new LiveStackError(
      'the JWT secret does not sign the service-role key. This stack is not signing with the ' +
        'local default; set AV_LIVE_JWT_SECRET to the secret `supabase status` reports.',
    );
  }
}

/** An `authenticated` token for `sub`, good for an hour. */
export async function mintUserJwt(secret: string, sub: string): Promise<string> {
  const header = b64url(encoder.encode(JSON.stringify({ alg: 'HS256', typ: 'JWT' })));
  const payload = b64url(
    encoder.encode(
      JSON.stringify({
        iss: 'supabase-demo',
        sub,
        role: 'authenticated',
        aud: 'authenticated',
        exp: Math.floor(Date.now() / 1000) + 3600,
      }),
    ),
  );
  return `${header}.${payload}.${await hmac(secret, `${header}.${payload}`)}`;
}

// ── fixtures ──────────────────────────────────────────────────────────────────

/**
 * A person with an account, to act as organizer. The seed links two; a stack
 * seeded without `auth.users` (seed.sql's fallback) gets one created here.
 */
export function organizerAuthUserId(dbUrl: string): string {
  const rows = sql(
    dbUrl,
    `select p.auth_user_id from public.person p
       join auth.users u on u.id = p.auth_user_id
      order by p.created_at limit 1`,
  );
  const found = rows[0];
  if (found !== undefined && found.length > 0) return found;

  const id = scalar(
    dbUrl,
    `insert into auth.users (id, email)
     values (gen_random_uuid(), 'contract-test-organizer@example.test')
     returning id`,
  );
  sql(
    dbUrl,
    `insert into public.person (auth_user_id, display_name, timezone, locale)
     values ('${id}', 'Contract Test Organizer', 'Asia/Kolkata', 'en')`,
  );
  return id;
}

/** YYYY-MM-DD, `days` from now in UTC. */
export function utcDatePlus(days: number): string {
  const d = new Date(Date.now() + days * 86_400_000);
  return d.toISOString().slice(0, 10);
}
