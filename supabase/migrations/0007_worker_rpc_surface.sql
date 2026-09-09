-- ============================================================================
-- 0007 — make the scheduler reachable by the worker.
--
-- Found by running the worker's TypeScript against the live stack rather than
-- against its own mocks. Two compounding defects:
--
--   1. Schema `app` is not exposed to PostgREST (config.toml lists only
--      public + graphql_public), so EVERY scheduler call over HTTP returned
--      PGRST106 "Invalid schema: app". claim_jobs, execute_reveal, tick — none
--      of them were reachable.
--   2. The worker's port called five functions that do not exist under any
--      schema: reveal_collection, send_collection_nudge,
--      close_collection_contributions, keepalive_ping, worker_health. It also
--      passed p_worker_id to record_heartbeat (which takes p_name) and
--      arguments to recompute_reveal_instants (which takes none).
--
-- The worker's 231 tests all passed throughout, because they mock the port.
-- Mocked tests validate the mock, not the contract.
--
-- Net effect: the reveal scheduler — which TECH.md §7.1 calls the
-- highest-consequence component in the system, where a mistimed reveal ruins a
-- birthday irrecoverably — could never have fired a single reveal in
-- production.
--
-- FIX: expose a deliberate, minimal surface rather than the whole `app` schema.
-- `app` holds internal machinery (stamp, current_person_id, seal) that must
-- never be callable over HTTP. app.tick already claims due jobs, dispatches
-- them, reaps expired leases and records the heartbeat, so ONE wrapper is the
-- entire worker-facing API.
-- ============================================================================

create or replace function public.scheduler_tick(
  p_worker text,
  p_limit  integer default 20)
returns jsonb
language sql
volatile
security definer
set search_path = ''
as $$
  select app.tick(p_worker, p_limit);
$$;

comment on function public.scheduler_tick(text, integer) is
  'The worker-facing scheduler entry point. Claims due jobs with FOR UPDATE '
  'SKIP LOCKED, runs them, reaps expired leases and records the heartbeat. '
  'Idempotent: every job is a guarded state transition, so a replay is a no-op '
  'that reports success (TECH.md 7.1).';

-- service_role ONLY. This runs jobs and must never be reachable from a browser.
revoke execute on function public.scheduler_tick(text, integer)
  from public, anon, authenticated;
grant  execute on function public.scheduler_tick(text, integer) to service_role;

-- Read-only health, for the alerting TECH.md §7.1 requires to be separate from
-- everything else: a dead worker produces a perfectly clean error rate, so the
-- heartbeat is what distinguishes "nothing went wrong" from "nothing ran".
create or replace function public.scheduler_health()
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select jsonb_build_object(
    'last_heartbeat_at', (select max(last_ok_at) from app.heartbeat),
    'due_now',           (select count(*) from app.scheduled_jobs
                           where state = 'pending' and run_at <= now()),
    'overdue',           (select count(*) from app.scheduled_jobs
                           where state = 'pending' and run_at < now() - interval '3 minutes'),
    'held_for_human',    (select count(*) from app.scheduled_jobs
                           where state = 'needs_attention'),
    'claimed',           (select count(*) from app.scheduled_jobs where state = 'claimed')
  );
$$;

revoke execute on function public.scheduler_health() from public, anon, authenticated;
grant  execute on function public.scheduler_health() to service_role;
