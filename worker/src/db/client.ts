/**
 * The only file in the worker's scheduler path that imports
 * `@supabase/supabase-js`. Everything else talks to `SchedulerRpc`.
 *
 * Transport: PostgREST over plain HTTPS. Workers cannot open a TCP socket to
 * Postgres without Hyperdrive, so `pg` and `postgres.js` are not options here —
 * and would be the wrong shape anyway, since the worker writes no SQL.
 *
 * Schema: `public`, and only `public`. The scheduler's internals live in schema
 * `app`, which supabase/config.toml deliberately keeps off the Data API; the two
 * functions the worker needs are exposed as `public.scheduler_tick` and
 * `public.scheduler_health` by migration 0007. Pointing this client at `app`
 * compiles and then answers PGRST106 on every call — which is exactly how the
 * previous port failed.
 *
 * Auth: the service-role key, which bypasses RLS. It arrives as a wrangler
 * secret and exists nowhere else. The web app never sees it (TECH.md §6).
 *
 * The client is untyped on purpose. The generated `database.types.ts` is
 * regenerated from the live schema by `make types`, and the two scheduler
 * wrappers are not in the committed copy yet; a typed `rpc()` here would either
 * fail to compile or need a cast that hides the very drift it is meant to catch.
 * The contract is enforced where it can be observed: `rpc-contract.test.ts`
 * runs against the real stack in CI's database job.
 */
import { createClient } from '@supabase/supabase-js';
import type { SchedulerRpc } from './scheduler-tick';

export function createServiceClient(supabaseUrl: string, serviceRoleKey: string): SchedulerRpc {
  const client = createClient(supabaseUrl, serviceRoleKey, {
    db: { schema: 'public' },
    auth: {
      persistSession: false,
      autoRefreshToken: false,
      detectSessionInUrl: false,
    },
    global: {
      headers: { 'x-client-info': 'appreciation-vault-worker' },
    },
  });

  return {
    async rpc(fn, args) {
      const { data, error } = await client.rpc(fn, args);
      return { data: data as unknown, error: error as unknown };
    },
  };
}
