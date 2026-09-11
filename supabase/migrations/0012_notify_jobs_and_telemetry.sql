-- ============================================================================
-- 0012_notify_jobs_and_telemetry.sql — two things that were quietly broken.
--
-- §1-§3  The notify jobs nothing can run.
--        app.execute_reveal enqueued `notify.reveal` and
--        `notify.moderation_outstanding`. Neither is in app.internal_job_types()
--        (0004 §4), so app.tick never claims them; nothing in worker/src claims
--        anything else either (worker/src/db/scheduler-tick.ts: the entire
--        worker-facing API is `public.scheduler_tick`, which passes
--        app.internal_job_types() to app.claim_jobs). Both were enqueued with
--        run_at = now() and not_after = null, so they sat `pending` with a
--        run_at in the past forever, out of reach of app.sweep_not_after, which
--        only holds rows that HAVE a not_after.
--
--        Every one of those rows is counted by public.scheduler_health as
--        `due_now` and, three minutes later, as `overdue` — the dashboard
--        TECH.md §7.1 says to watch above every other part of the system. One
--        revealed collection with outstanding moderation permanently added two
--        to both counters. A dashboard that is non-zero in normal operation is
--        a dashboard nobody reads, and the thing it is there to show is a
--        reveal that did not happen.
--
--        They are REMOVED rather than handled, because in Stage 1 there is
--        nothing for them to do:
--          - `notify.reveal` carried recipient_person_id, which implies a direct
--            recipient channel. There is none and there must not be one:
--            public.person has no phone or email column by design, the
--            organizer's reveal hand-off is deliberately human (FEATURES.md
--            §4.5, RUNBOOK.md §2.3 below), and surprise is the default
--            (STRATEGY.md §3 decision 8) so no outbound message may name the
--            recipient. A job type whose name promises delivery to the
--            recipient cannot be made honest by giving it a handler; it had to
--            lose the name.
--          - `notify.moderation_outstanding` carried no address either, and the
--            fact it was built to announce is already durable in the row:
--            app.execute_reveal sets collection.moderation_outstanding_at in
--            the same transaction, and sync_pull projects collection with `*`.
--            The organizer's own screens read that; a queue row was never what
--            told anyone anything.
--        Nothing is lost: no client, no worker path and no document ever read
--        either row. `git grep notify\.` finds only the two enqueues, their
--        mention in RUNBOOK.md §2 (corrected in this change) and the
--        parenthetical in 0008 §7 — which is now stale in one detail worth
--        stating plainly here rather than re-issuing that file's comment: there
--        are no worker-exclusive job types at all in Stage 1, so the
--        'scheduler' heartbeat is the only liveness signal there is to want.
--
--        When organizer email lands (TECH.md §7.2 job 3 — it needs the domain
--        first), the job type is registered in §3's list, given a handler, and
--        named for the organizer, who is the only party with an address. It
--        must never carry recipient_person_id, must name no recipient, and must
--        carry no count (DESIGN.md §13).
--
-- §4     The telemetry outcome the server rejects.
--        public.surfacing_event.outcome was `text check (outcome in
--        ('shown','opened','dismissed'))` while shared/…/Enums.kt's
--        SurfacingOutcome has four values and the reader emits `next` on every
--        forward move. So every forward move was a 400 at PostgREST,
--        SupabasePush classified it INVALID, and the outbox dropped the row
--        with a SYNC_PUSH_REJECTED warning — noise that masks real rejections
--        during the 14-day closed test, when those log lines are the only
--        instrument there is. The column becomes a pg enum, like
--        public.surfacing_channel beside it, so the two declarations cannot
--        drift again silently: adding a value is a migration on both sides.
--
--        What is deliberately NOT added: any column saying WHY something was
--        surfaced. A `trigger`/`reason`/`context` column carrying
--        `moment_of_need` would make, by schema, on a row an operator can read,
--        exactly the inference STRATEGY.md §3 decision 9 refuses to make with a
--        sensor ("No detection, ever"). `channel` already distinguishes widget
--        from notification from in-app, and which in-app entry point was used
--        is inferable from row shape where it matters at all.
--
-- VERIFICATION NOTE. Applied and exercised on the local Supabase stack through
-- `make db-test` (supabase db reset, then every supabase/tests/*.sql).
-- supabase/tests/08_notify_and_telemetry.sql is the new coverage: that a reveal
-- with and without outstanding moderation enqueues nothing but `reveal` and
-- leaves scheduler_health's due_now unmoved, that app.enqueue_job now refuses
-- an unrunnable job type, that every live job row is claimable by app.tick, and
-- that an owner can finally write `next`.
--
-- Conventions are those of 0003: every SECURITY DEFINER function sets
-- search_path = '' and schema-qualifies every reference.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1. app.execute_reveal, without the two enqueues.
--
-- CREATE OR REPLACE, so the ACL 0007 §1 set (service_role only, never anon or
-- authenticated) is preserved. The body is 0009 §4's, character for character,
-- minus the two `perform app.enqueue_job('notify.…')` calls. Everything TECH.md
-- §7.1 requires is therefore untouched and is listed here so a reader does not
-- have to diff to be sure: the row lock, the 23503 on an unknown collection,
-- the idempotent replay, the cancelled-collection success, the 22023 when the
-- collection is not `scheduled`, rule 1 (once scheduled it fires, consulting
-- nothing else), rule 4 (incomplete moderation never blocks the birthday),
-- moderation_outstanding_at, and the return shape that RUNBOOK.md §2.3 and
-- tests/03 TEST 10c read.
-- ---------------------------------------------------------------------------

create or replace function app.execute_reveal(p_collection_id uuid)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_coll        public.collection%rowtype;
  v_now         timestamptz := clock_timestamp();
  v_revealed    integer := 0;
  v_outstanding integer := 0;
  v_n           integer;
begin
  select * into v_coll from public.collection where id = p_collection_id for update;

  if v_coll.id is null then
    raise exception 'no such collection %', p_collection_id using errcode = '23503';
  end if;

  -- Replay: a no-op that reports success.
  if v_coll.state = 'revealed' then
    return jsonb_build_object('collection_id', p_collection_id,
                              'already_revealed', true,
                              'revealed', 0, 'outstanding', 0);
  end if;

  -- A cancelled collection reveals nothing, and that is also a success: the
  -- job must not sit in the queue failing forever.
  if v_coll.state = 'cancelled' then
    return jsonb_build_object('collection_id', p_collection_id,
                              'cancelled', true, 'revealed', 0, 'outstanding', 0);
  end if;

  -- The guard. Only a scheduled collection reveals.
  update public.collection set state = 'revealed'
   where id = p_collection_id and state = 'scheduled';
  get diagnostics v_n = row_count;
  if v_n = 0 then
    raise exception 'collection % is % , not scheduled', p_collection_id, v_coll.state
      using errcode = '22023';
  end if;

  -- NOTE: nothing else is consulted anywhere in this function. Scheduling is
  -- the only gate (public.schedule_reveal, 0009 §1). Once scheduled, the
  -- reveal fires unconditionally (TECH.md §7.1 rule 1, RUNBOOK.md §0).

  update public.item
     set revealed_at = v_now
   where collection_id = p_collection_id
     and moderation_state = 'approved'
     and revealed_at is null;
  get diagnostics v_revealed = row_count;

  select count(*) into v_outstanding
    from public.item i
   where i.collection_id = p_collection_id
     and i.moderation_state in ('pending', 'auto_held');

  if v_outstanding > 0 then
    -- The birthday happens anyway (TECH.md §7.1 rule 4). The organizer can
    -- approve at any point afterwards; each of those approvals reveals its own
    -- item immediately, through t_item_reveal_late_approval (0004). No second
    -- reveal job is enqueued and none is needed — the remainder is not on a
    -- timer, it is on the organizer.
    --
    -- This stamp is the record, and it is the whole record: it rides sync_pull
    -- and the organizer's screens read it. 0004 also enqueued
    -- notify.moderation_outstanding here; nothing could ever run it, and it
    -- announced a fact the row already carries. See this file's header.
    update public.collection
       set moderation_outstanding_at = v_now
     where id = p_collection_id;
  end if;

  return jsonb_build_object('collection_id', p_collection_id,
                            'already_revealed', false,
                            'revealed', v_revealed,
                            'outstanding', v_outstanding);
end;
$$;

comment on function app.execute_reveal(uuid) is
  'Reveals a scheduled collection: state to revealed, revealed_at on every '
  'approved item, moderation_outstanding_at when something is still pending. '
  'Enqueues NOTHING. Nobody is notified by this call — the reveal hand-off to '
  'the recipient is human and the organizer holds it (RUNBOOK.md §2.3). '
  'service_role only; idempotent and replayable (TECH.md §7.1).';

-- ---------------------------------------------------------------------------
-- §2. Retire the rows that are already in a database.
--
-- A fresh `supabase db reset` has none of these, because §1 applies before the
-- seed and nothing in the seed reveals. A deployed project has one per revealed
-- collection, each of them inflating due_now and overdue for as long as the
-- project lives.
--
-- `cancelled`, not `done`: they never ran, and a 'done' row would claim they
-- did. `cancelled` is outside the live-dedupe index (0004 §0), so it also
-- cannot block next year's 'collection:<id>' key. `delete` is the other
-- defensible answer and is not taken: the rows are the only surviving evidence
-- of which collections revealed before this migration, and last_error says in
-- one string why they stopped.
-- ---------------------------------------------------------------------------

update app.scheduled_jobs
   set state         = 'cancelled',
       lease_owner   = null,
       lease_expires_at = null,
       last_error    = 'retired_0012_no_handler',
       last_error_at = clock_timestamp()
 where job_type like 'notify.%'
   and state in ('pending', 'claimed', 'needs_attention');

-- ---------------------------------------------------------------------------
-- §3. The guard, so this class of bug cannot recur.
--
-- The defect was not the two job types. It was that a job type with no handler
-- could be enqueued at all, and that the consequence was invisible except as a
-- slowly rising number on a dashboard. A queue row is a promise that something
-- will run; if nothing claims the type, the promise is false at the moment it
-- is made, so that is where it fails now.
--
-- app.known_job_types() is the union of what the database runs itself and what
-- the external worker claims. The worker's list is EMPTY and that is not an
-- oversight: worker/src/db/scheduler-tick.ts calls exactly one RPC,
-- public.scheduler_tick, which dispatches only app.internal_job_types(). There
-- is no code path in this repository by which a worker claims anything else, so
-- a type added to the worker list without that path being built would re-create
-- this very bug — which is why the list is a function a migration must change,
-- named so the omission is obvious to whoever next adds email.
-- ---------------------------------------------------------------------------

create function app.worker_job_types()
returns text[]
language sql
immutable
set search_path = ''
as $$
  -- EMPTY in Stage 1. Nothing outside the database claims a job type; the
  -- worker's only call is public.scheduler_tick, which runs the internal ones.
  -- Adding a name here is a promise that a worker claims it — build that path
  -- first, or the row rots in `pending` and public.scheduler_health reports a
  -- backlog that no human action can clear.
  select array[]::text[]
$$;

comment on function app.worker_job_types() is
  'Job types the EXTERNAL worker claims. Empty in Stage 1 by design. A name '
  'added here without a worker that claims it re-creates the 0012 defect.';

create function app.known_job_types()
returns text[]
language sql
immutable
set search_path = ''
as $$
  select app.internal_job_types() || app.worker_job_types()
$$;

comment on function app.known_job_types() is
  'Every job type something can actually run. app.enqueue_job refuses anything '
  'else, so an unrunnable row can never reach the queue and never inflate '
  'public.scheduler_health (TECH.md §7.1).';

-- CREATE OR REPLACE keeps the ACL. 0004 §1's body, with one check added at the
-- top; the upsert, the live-dedupe conflict target, the never-disturb-a-claimed
-- -job rule and the idempotent return are unchanged.
create or replace function app.enqueue_job(
  p_job_type   text,
  p_dedupe_key text,
  p_run_at     timestamptz,
  p_not_after  timestamptz default null,
  p_payload    jsonb default '{}'::jsonb)
returns bigint
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_id bigint;
begin
  -- A job nothing claims is not a scheduled job, it is a permanent entry on the
  -- one dashboard TECH.md §7.1 says to watch above all others. Fail here, where
  -- a human is reading a stack trace, rather than in three months on a graph.
  if not (p_job_type = any (app.known_job_types())) then
    raise exception 'no handler for job type %', p_job_type
      using errcode = '22023',
            hint = 'register it in app.internal_job_types() or app.worker_job_types() '
                   'and give it a handler first';
  end if;

  insert into app.scheduled_jobs (job_type, dedupe_key, run_at, not_after, payload)
  values (p_job_type, p_dedupe_key, p_run_at, p_not_after, coalesce(p_payload, '{}'::jsonb))
  on conflict (job_type, dedupe_key)
    where state in ('pending', 'claimed', 'needs_attention')
  do update
     set run_at    = excluded.run_at,
         not_after = excluded.not_after,
         payload   = excluded.payload
   where scheduled_jobs.state = 'pending'   -- never disturb a job in flight
  returning id into v_id;

  if v_id is null then
    -- A live job already exists and is claimed or awaiting a human. Enqueue is
    -- idempotent: report the existing job rather than creating a duplicate.
    select j.id into v_id
      from app.scheduled_jobs j
     where j.job_type = p_job_type and j.dedupe_key = p_dedupe_key
       and j.state in ('pending', 'claimed', 'needs_attention');
  end if;
  return v_id;
end;
$$;

comment on function app.enqueue_job(text, text, timestamptz, timestamptz, jsonb) is
  'Idempotent enqueue, one live row per (job_type, dedupe_key). Raises 22023 '
  'for a job type no handler claims (app.known_job_types()).';

-- ---------------------------------------------------------------------------
-- §4. public.surfacing_event.outcome becomes an enum.
--
-- The four labels are exactly SurfacingOutcome's, in its declared order:
-- shown, opened, dismissed, next. `opened` and `dismissed` are currently
-- emitted by nothing and stay anyway — the enum's job is to BE the Kotlin
-- declaration, and a server that silently accepts fewer values than the client
-- can serialise is how this defect happened in the first place. The column
-- keeps its `shown` default, its NOT NULL, and its column-level INSERT grant
-- to `authenticated` (0002); RLS is unchanged — only a vault's owner may write
-- one, and only about their own vault.
--
-- An invalid value now fails as 22P02 rather than 23514. Both are a 400 through
-- PostgREST and both are classified INVALID by SupabasePush, so the client
-- behaviour on a genuinely bad value is unchanged; what changes is that the
-- value the reader actually emits is no longer one of them.
--
-- AFTER APPLYING: `make types` regenerates web/src/lib/db/database.types.ts and
-- worker/src/db/database.types.ts, where `outcome` stops being `string` and
-- becomes Database["public"]["Enums"]["surfacing_outcome"]. No TypeScript in
-- either tree reads or writes this column today (only Android does), so nothing
-- breaks either way — but `make check`'s stale-artefact gate compares the
-- generated files against the schema and will fail until they are regenerated.
-- ---------------------------------------------------------------------------

create type public.surfacing_outcome as enum ('shown', 'opened', 'dismissed', 'next');

comment on type public.surfacing_outcome is
  'What the owner did after something surfaced. Mirrors SurfacingOutcome in '
  'shared/…/model/Enums.kt EXACTLY; adding a value is a migration on both '
  'sides. `next` is what the reader emits on a forward move, and the text '
  'check constraint this type replaced rejected it (0012 §4).';

alter table public.surfacing_event
  alter column outcome drop default;

-- Named by Postgres when 0001 created it inline; asserted rather than assumed,
-- so this migration fails loudly if some other change renamed it.
do $$
begin
  if not exists (select 1 from pg_constraint
                  where conrelid = 'public.surfacing_event'::regclass
                    and conname  = 'surfacing_event_outcome_check') then
    raise exception '0012 §4: surfacing_event_outcome_check is not where 0001 left it';
  end if;
end $$;

alter table public.surfacing_event
  drop constraint surfacing_event_outcome_check;

alter table public.surfacing_event
  alter column outcome type public.surfacing_outcome
  using outcome::public.surfacing_outcome;

alter table public.surfacing_event
  alter column outcome set default 'shown'::public.surfacing_outcome;

comment on column public.surfacing_event.outcome is
  'shown / opened / dismissed / next. There is deliberately NO column here '
  'recording WHY a row was surfaced: a trigger or reason of moment_of_need '
  'would write the inference STRATEGY.md §3 decision 9 refuses to make ("No '
  'detection, ever") onto a row an operator can read. `channel` carries the '
  'only dimension this ledger is allowed to have.';

comment on table public.surfacing_event is
  'Surfacing telemetry: vault_id, item_id, channel, outcome, occurred_at. IDs '
  'only, never content (TECH.md §6) — and these four facts DO reach a server '
  'the operator can read, which is what the Play Data safety form must say '
  '(RELEASE.md). No retention job exists in Stage 1; RUNBOOK.md §6.4 carries '
  'the volume query and the decision.';
