-- ============================================================================
-- 0004_scheduler.sql — scheduled_jobs and the reveal
--
-- TECH.md §7.1: the reveal scheduler is the highest-consequence component in
-- the system. A missed or mistimed reveal is a ruined birthday and an
-- unrecoverable first impression, for the organizer who paid, the contributors
-- who wrote, and the recipient. The four rules from §7.1 are implemented here
-- and each is marked where it lands.
--
-- VERIFICATION NOTE. Applied and exercised on a throwaway PostgreSQL 17.11
-- cluster: enqueue idempotency, concurrent claiming, lease expiry and reaping,
-- the not_after hold, a reveal with outstanding moderation, and a replayed
-- reveal were all run. NOT verified: pg_cron (the guarded block at the end is
-- a no-op on a cluster without the extension, which is the case here), and the
-- behaviour of the external worker process, which does not exist yet. Docker is
-- not running, so the Supabase stack was never started.
--
-- The table lives in schema `app`, not `public`: it is server infrastructure,
-- it must never appear on the Data API, and only service_role touches it.
-- ============================================================================

create type app.job_state as enum (
  'pending', 'claimed', 'done', 'failed', 'needs_attention', 'cancelled');

create table app.scheduled_jobs (
  id               bigint generated always as identity primary key,
  job_type         text not null check (job_type ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$'),
  dedupe_key       text not null check (length(dedupe_key) between 1 and 200),
  run_at           timestamptz not null,
  -- TECH.md §7.1 rule 3. End of the RECIPIENT's local day. Arriving at 23:50
  -- local is late but still a birthday; 00:10 the next day is the wrong day,
  -- and firing it then is worse than holding it.
  not_after        timestamptz,
  state            app.job_state not null default 'pending',
  attempts         integer not null default 0 check (attempts >= 0),
  max_attempts     integer not null default 8 check (max_attempts > 0),
  -- IDs only. TECH.md §6: no message content in logs, ever — and a job payload
  -- is a log. The check makes the rule mechanical rather than a convention.
  payload          jsonb not null default '{}'::jsonb,
  lease_owner      text,
  lease_expires_at timestamptz,
  claimed_at       timestamptz,
  last_error       text,
  last_error_at    timestamptz,
  created_at       timestamptz not null default clock_timestamp(),
  updated_at       timestamptz not null default clock_timestamp(),
  constraint job_payload_ids_only check (
    jsonb_typeof(payload) = 'object'
    and not (payload ?| array['body', 'text', 'message', 'content',
                              'what_happened', 'why_it_mattered', 'display_name'])),
  constraint job_lease_shape check ((lease_owner is null) = (lease_expires_at is null)),
  constraint job_not_after_sane check (not_after is null or not_after >= run_at)
);

comment on column app.scheduled_jobs.last_error is
  'Never message content. Workers pass an error class and ids only (TECH.md §6).';

-- Idempotency. At most one LIVE job per (job_type, dedupe_key); completed,
-- failed and cancelled rows fall out of the index so next year''s birthday can
-- be enqueued under the same key.
create unique index scheduled_jobs_live_dedupe_idx
  on app.scheduled_jobs (job_type, dedupe_key)
  where state in ('pending', 'claimed', 'needs_attention');

create index scheduled_jobs_due_idx on app.scheduled_jobs (run_at, id)
  where state = 'pending';
create index scheduled_jobs_lease_idx on app.scheduled_jobs (lease_expires_at)
  where state = 'claimed';
create index scheduled_jobs_attention_idx on app.scheduled_jobs (updated_at)
  where state in ('needs_attention', 'failed');

create trigger t_scheduled_jobs_touch
  before insert or update on app.scheduled_jobs
  for each row execute function app.touch_plain();

-- Heartbeat ledger. TECH.md §7.1: "The heartbeat matters more than the error
-- rate. A dead worker produces a perfectly clean error rate."
create table app.heartbeat (
  name       text primary key,
  last_ok_at timestamptz not null default clock_timestamp(),
  updated_at timestamptz not null default clock_timestamp()
);

create trigger t_heartbeat_touch
  before insert or update on app.heartbeat
  for each row execute function app.touch_plain();

-- ---------------------------------------------------------------------------
-- 1. Queue operations
-- ---------------------------------------------------------------------------

create function app.enqueue_job(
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

-- FOR UPDATE SKIP LOCKED: several workers may poll the same minute without
-- blocking each other or handing the same job out twice.
create function app.claim_jobs(
  p_worker    text,
  p_limit     integer default 20,
  p_lease     interval default interval '5 minutes',
  p_job_types text[] default null)
returns setof app.scheduled_jobs
language sql
volatile
security definer
set search_path = ''
as $$
  with due as (
    select j.id
      from app.scheduled_jobs j
     where j.state = 'pending'
       and j.run_at <= clock_timestamp()
       and (p_job_types is null or j.job_type = any (p_job_types))
     order by j.run_at, j.id
     limit greatest(coalesce(p_limit, 20), 1)
     for update skip locked
  )
  update app.scheduled_jobs j
     set state            = 'claimed',
         attempts         = j.attempts + 1,
         lease_owner      = p_worker,
         lease_expires_at = clock_timestamp() + p_lease,
         claimed_at       = clock_timestamp()
    from due
   where j.id = due.id
  returning j.*;
$$;

create function app.complete_job(p_job_id bigint, p_worker text)
returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_n integer;
begin
  update app.scheduled_jobs
     set state = 'done', lease_owner = null, lease_expires_at = null
   where id = p_job_id and state = 'claimed' and lease_owner = p_worker;
  get diagnostics v_n = row_count;
  return v_n = 1;
end;
$$;

create function app.fail_job(
  p_job_id   bigint,
  p_worker   text,
  p_error    text,
  p_retry_in interval default interval '1 minute')
returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_n integer;
begin
  update app.scheduled_jobs
     set state = case when attempts >= max_attempts then 'failed'
                     else 'pending' end::app.job_state,
         -- clamped so a retry can never be pushed past not_after, which
         -- would violate job_not_after_sane; the sweep holds it instead.
         run_at = case when attempts >= max_attempts
                       then run_at
                       else least(clock_timestamp() + p_retry_in,
                                  coalesce(not_after, 'infinity'::timestamptz)) end,
         lease_owner = null,
         lease_expires_at = null,
         -- left(): a bounded error CLASS, never a message body.
         last_error = left(coalesce(p_error, ''), 500),
         last_error_at = clock_timestamp()
   where id = p_job_id and state = 'claimed' and lease_owner = p_worker;
  get diagnostics v_n = row_count;
  return v_n = 1;
end;
$$;

-- Lease reaper. A worker that is killed mid-job leaves a 'claimed' row that
-- nothing would ever pick up again; without this, one crash silently drops a
-- reveal. A job that has burned its attempts this way is a human problem, not
-- a retry problem.
create function app.reap_leases()
returns integer
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_n integer;
begin
  update app.scheduled_jobs
     set state = case when attempts >= max_attempts then 'needs_attention'
                     else 'pending' end::app.job_state,
         lease_owner = null,
         lease_expires_at = null,
         last_error = 'lease_expired',
         last_error_at = clock_timestamp()
   where state = 'claimed' and lease_expires_at < clock_timestamp();
  get diagnostics v_n = row_count;
  return v_n;
end;
$$;

-- TECH.md §7.1 rule 3, the other half: past not_after a job HOLDS for a human
-- rather than firing on the wrong day. It is never silently dropped and never
-- silently fired.
create function app.sweep_not_after()
returns integer
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_n integer;
begin
  update app.scheduled_jobs
     set state = 'needs_attention',
         lease_owner = null,
         lease_expires_at = null,
         last_error = 'past_not_after',
         last_error_at = clock_timestamp()
   where state in ('pending', 'claimed')
     and not_after is not null
     and not_after < clock_timestamp();
  get diagnostics v_n = row_count;
  return v_n;
end;
$$;

-- ---------------------------------------------------------------------------
-- 2. Payment gates SCHEDULING, not firing (STRATEGY.md §3)
--
-- The earlier wording put the charge at the point of sending the reveal. If the
-- reveal job checked `paid` when it fires, a card that expires between
-- scheduling and the birthday produces a recipient who did nothing wrong
-- receiving nothing on their birthday — at a moment nobody can go back and fix.
-- A refund is recoverable; a missed birthday is not.
--
-- So: paid is a precondition HERE, and app.execute_reveal() below does not
-- read it. Do not add a payment check there.
-- ---------------------------------------------------------------------------

create function public.mark_collection_paid(
  p_collection_id  uuid,
  p_provider       text,
  p_payment_ref    text,
  p_currency       text,
  p_amount_minor   bigint)
returns void
language plpgsql
volatile
security definer
set search_path = ''
as $$
begin
  -- Guarded transition: a replayed payment webhook is a no-op that succeeds.
  update public.collection
     set paid = true,
         paid_at = coalesce(paid_at, clock_timestamp()),
         payment_provider = p_provider,
         payment_ref = p_payment_ref,
         currency = p_currency,
         amount_minor = p_amount_minor
   where id = p_collection_id
     and paid is false;
end;
$$;

comment on function public.mark_collection_paid(uuid, text, text, text, bigint) is
  'Called by the Razorpay/Paddle webhook handler as service_role only. Never '
  'granted to authenticated: a client must not be able to mark itself paid.';

create function public.schedule_reveal(p_collection_id uuid)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_coll      public.collection%rowtype;
  v_not_after timestamptz;
  v_job       bigint;
begin
  if not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;

  select * into v_coll from public.collection where id = p_collection_id for update;

  if v_coll.state = 'revealed' then
    return jsonb_build_object('collection_id', p_collection_id, 'already_revealed', true);
  end if;
  if v_coll.state = 'cancelled' then
    raise exception 'collection % is cancelled', p_collection_id using errcode = '22023';
  end if;
  if not v_coll.paid then
    raise exception 'payment is required before a reveal can be scheduled'
      using errcode = '42501';
  end if;

  -- reveal_at is derived from the intent by t_collection_reveal_at and
  -- recomputed nightly by app.recompute_reveal_instants().
  if v_coll.reveal_at <= clock_timestamp() then
    raise exception 'reveal_at % is not in the future', v_coll.reveal_at
      using errcode = '22023';
  end if;

  v_not_after := ((v_coll.reveal_local_date + 1)::timestamp
                    at time zone v_coll.reveal_timezone) - interval '1 microsecond';

  update public.collection set state = 'scheduled'
   where id = p_collection_id and state is distinct from 'scheduled';

  v_job := app.enqueue_job(
    'reveal',
    'collection:' || p_collection_id::text,
    v_coll.reveal_at,
    v_not_after,
    jsonb_build_object('collection_id', p_collection_id));

  return jsonb_build_object('collection_id', p_collection_id,
                            'job_id', v_job,
                            'run_at', v_coll.reveal_at,
                            'not_after', v_not_after);
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. The reveal itself
--
-- TECH.md §7.1 rule 1: every job is a state TRANSITION guarded by a WHERE
-- clause, not an action. If the transition already happened, the job succeeds
-- having done nothing. Idempotency comes from the guard, not from the worker
-- being careful — which is what makes replay safe after a crash, a duplicate
-- delivery, or a manual re-run.
--
-- TECH.md §7.1 rule 4: incomplete moderation must NEVER block a reveal. An
-- organizer who stops three messages short the night before is the likeliest
-- real-world failure. Reveal what is approved, notify the organizer about the
-- remainder, and let the birthday happen.
-- ---------------------------------------------------------------------------

create function app.execute_reveal(p_collection_id uuid)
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

  -- NOTE: v_coll.paid is deliberately not consulted anywhere in this function.
  -- Payment gated the scheduling (§2 above). Once scheduled, the reveal fires
  -- unconditionally.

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
    -- The birthday happens anyway (TECH.md §7.1 rule 4). The organizer is told
    -- what is still waiting and can approve at any point afterwards; each of
    -- those approvals reveals its own item immediately, through
    -- t_item_reveal_late_approval below. No second reveal job is enqueued and
    -- none is needed — the remainder is not on a timer, it is on the organizer.
    update public.collection
       set moderation_outstanding_at = v_now
     where id = p_collection_id;

    perform app.enqueue_job(
      'notify.moderation_outstanding',
      'collection:' || p_collection_id::text || ':' || to_char(v_now, 'YYYYMMDDHH24MISS'),
      v_now, null,
      jsonb_build_object('collection_id', p_collection_id, 'outstanding', v_outstanding));
  end if;

  perform app.enqueue_job(
    'notify.reveal',
    'collection:' || p_collection_id::text,
    v_now, null,
    jsonb_build_object('collection_id', p_collection_id,
                       'recipient_person_id', v_coll.recipient_person_id,
                       'revealed', v_revealed));

  return jsonb_build_object('collection_id', p_collection_id,
                            'already_revealed', false,
                            'revealed', v_revealed,
                            'outstanding', v_outstanding);
end;
$$;

-- Late approvals. An item approved after its collection has already revealed
-- must still reach the recipient; it is revealed the moment it is approved.
--
-- Guarded by c.state = 'revealed' and i.revealed_at is null, so it is a no-op
-- before the reveal and a no-op on replay — TECH.md §7.1 rule 1, the same shape
-- as every other transition here. Idempotent, so calling it too often is free.
create function app.reveal_late_approvals(p_collection_id uuid)
returns integer
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_n integer;
begin
  update public.item i
     set revealed_at = clock_timestamp()
    from public.collection c
   where i.collection_id = c.id
     and c.id = p_collection_id
     and c.state = 'revealed'
     and i.moderation_state = 'approved'
     and i.revealed_at is null;
  get diagnostics v_n = row_count;
  return v_n;
end;
$$;

-- ...and the thing that CALLS it. Without this the function above is dead code
-- and TECH.md §7.1 rule 4 is only half implemented: the reveal correctly does
-- not wait for moderation, but the messages left behind then never arrive at
-- all. public.moderate_item() writes moderation_state and nothing else, and
-- item_select_owner (0002) is `revealed_at is not null` — so an item approved
-- the morning after the birthday would stay invisible to the recipient for
-- ever, silently and permanently. That is the loss TECH.md §5.1 calls the worst
-- failure this product has.
--
-- A trigger rather than a line inside moderate_item, for the same reason as
-- t_collection_recipient_owns_vault: the invariant must hold for every writer
-- of moderation_state, including service_role, a support fix and any later RPC.
--
-- AFTER, not BEFORE: AFTER ROW triggers are queued and fired once the statement
-- has finished, so a bulk approve cannot have this function update a row the
-- outer statement has not reached yet. The first queued event does the work and
-- the rest match nothing. The nested UPDATE writes only revealed_at, so it
-- re-fires neither this trigger (UPDATE OF moderation_state) nor
-- t_item_collected_anchor — but it does fire t_item_touch, which is the point:
-- app.stamp() re-stamps the row so it enters the sync delta at that moment
-- (TECH.md §5.2) instead of being skipped.
create function app.reveal_late_approval()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform app.reveal_late_approvals(new.collection_id);
  return null;
end;
$$;

create trigger t_item_reveal_late_approval
  after update of moderation_state on public.item
  for each row
  when (new.collection_id is not null
        and new.moderation_state = 'approved'
        and new.revealed_at is null)
  execute function app.reveal_late_approval();

-- TECH.md §7.1 rule 2: the instant is DERIVED and recomputed nightly.
-- Governments change DST rules with weeks of notice; an instant frozen months
-- earlier then fires an hour off, and near midnight that is the wrong DAY.
-- The no-op write to reveal_local_date re-fires t_collection_reveal_at, which
-- recomputes reveal_at against the tzdata the server has TODAY.
create function app.recompute_reveal_instants()
returns integer
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_n integer;
begin
  update public.collection
     set reveal_local_date = reveal_local_date
   where state = 'scheduled';
  get diagnostics v_n = row_count;

  update app.scheduled_jobs j
     set run_at    = c.reveal_at,
         not_after = ((c.reveal_local_date + 1)::timestamp
                        at time zone c.reveal_timezone) - interval '1 microsecond'
    from public.collection c
   where j.job_type = 'reveal'
     and j.state = 'pending'
     and j.dedupe_key = 'collection:' || c.id::text
     and (j.run_at is distinct from c.reveal_at);

  return v_n;
end;
$$;

-- ---------------------------------------------------------------------------
-- 4. Heartbeat and the dispatcher
-- ---------------------------------------------------------------------------

create function app.record_heartbeat(p_name text default 'scheduler')
returns timestamptz
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_now  timestamptz := clock_timestamp();
  v_next timestamptz := v_now + interval '5 minutes';
begin
  insert into app.heartbeat (name, last_ok_at) values (p_name, v_now)
  on conflict (name) do update set last_ok_at = v_now;

  -- Time-bucketed dedupe key, so the next occurrence can be enqueued while the
  -- current one is still 'claimed' and therefore still in the live-dedupe index.
  perform app.enqueue_job('heartbeat',
                          p_name || ':' || to_char(v_next, 'YYYYMMDDHH24MI'),
                          v_next, null,
                          jsonb_build_object('name', p_name));
  return v_now;
end;
$$;

comment on function app.record_heartbeat(text) is
  'TECH.md §7.1: alert on app.heartbeat.last_ok_at going stale, SEPARATELY '
  'from the error rate. A dead worker has a perfectly clean error rate.';

-- Job types this database can execute by itself. Anything else — email, FCM,
-- R2 deletion — is claimed by the external worker instead.
create function app.internal_job_types()
returns text[]
language sql
immutable
set search_path = ''
as $$
  select array['reveal', 'heartbeat',
               'maintenance.recompute_reveals', 'maintenance.reap']::text[]
$$;

create function app.run_job(p_job_id bigint)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_job app.scheduled_jobs%rowtype;
  v_res jsonb;
begin
  select * into v_job from app.scheduled_jobs where id = p_job_id;
  if v_job.id is null then
    raise exception 'no such job %', p_job_id using errcode = '23503';
  end if;

  -- TECH.md §7.1 rule 3, enforced at the last possible moment: a job that has
  -- passed not_after must not fire, even if it was claimed while still in time.
  if v_job.not_after is not null and clock_timestamp() > v_job.not_after then
    update app.scheduled_jobs
       set state = 'needs_attention', lease_owner = null, lease_expires_at = null,
           last_error = 'past_not_after', last_error_at = clock_timestamp()
     where id = p_job_id;
    return jsonb_build_object('job_id', p_job_id, 'held', true,
                              'reason', 'past_not_after');
  end if;

  case v_job.job_type
    when 'reveal' then
      v_res := app.execute_reveal((v_job.payload ->> 'collection_id')::uuid);
    when 'heartbeat' then
      v_res := jsonb_build_object(
        'last_ok_at',
        app.record_heartbeat(coalesce(v_job.payload ->> 'name', 'scheduler')));
    when 'maintenance.recompute_reveals' then
      v_res := jsonb_build_object('collections', app.recompute_reveal_instants());
      perform app.enqueue_job('maintenance.recompute_reveals',
                              to_char(clock_timestamp() + interval '1 day', 'YYYYMMDD'),
                              date_trunc('day', clock_timestamp() + interval '1 day')
                                + interval '2 hours');
    when 'maintenance.reap' then
      v_res := jsonb_build_object('reaped', app.reap_leases(),
                                  'held', app.sweep_not_after());
      perform app.enqueue_job('maintenance.reap',
                              to_char(clock_timestamp() + interval '5 minutes',
                                      'YYYYMMDDHH24MI'),
                              clock_timestamp() + interval '5 minutes');
    else
      -- Claimed by the external worker, not by the database.
      return jsonb_build_object('job_id', p_job_id, 'handled', false,
                                'job_type', v_job.job_type);
  end case;

  return jsonb_build_object('job_id', p_job_id, 'handled', true,
                            'job_type', v_job.job_type, 'result', v_res);
end;
$$;

-- One poll. Boring and debuggable, exactly as TECH.md §5 asks for. Each job
-- runs inside its own subtransaction, so one bad job cannot take the batch
-- down with it and the claim survives to be recorded as a failure.
create function app.tick(p_worker text default 'db', p_limit integer default 20)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_job     app.scheduled_jobs%rowtype;
  v_ok      integer := 0;
  v_failed  integer := 0;
  v_results jsonb := '[]'::jsonb;
begin
  perform app.reap_leases();
  perform app.sweep_not_after();

  for v_job in
    select * from app.claim_jobs(p_worker, p_limit, interval '5 minutes',
                                 app.internal_job_types())
  loop
    begin
      v_results := v_results || app.run_job(v_job.id);
      perform app.complete_job(v_job.id, p_worker);
      v_ok := v_ok + 1;
    exception when others then
      -- SQLSTATE only. Never sqlerrm, which can quote a row value and a row
      -- value can be message content (TECH.md §6).
      perform app.fail_job(v_job.id, p_worker, 'sqlstate:' || sqlstate);
      v_failed := v_failed + 1;
    end;
  end loop;

  return jsonb_build_object('worker', p_worker, 'ok', v_ok, 'failed', v_failed,
                            'results', v_results);
end;
$$;

-- ---------------------------------------------------------------------------
-- 5. Bootstrap the recurring jobs
-- ---------------------------------------------------------------------------

select app.enqueue_job('heartbeat',
                       'scheduler:' || to_char(clock_timestamp(), 'YYYYMMDDHH24MI'),
                       clock_timestamp(), null,
                       jsonb_build_object('name', 'scheduler'));

select app.enqueue_job('maintenance.reap',
                       to_char(clock_timestamp(), 'YYYYMMDDHH24MI'),
                       clock_timestamp());

select app.enqueue_job('maintenance.recompute_reveals',
                       to_char(clock_timestamp(), 'YYYYMMDD'),
                       clock_timestamp());

-- ---------------------------------------------------------------------------
-- 6. Optional pg_cron wiring
--
-- UNVERIFIED. Docker is not running here and the throwaway cluster used to
-- check this file has no pg_cron, so this block was only observed to take its
-- exception path cleanly. The external worker of TECH.md §5 calling
-- app.tick() every minute is the primary path; this is a belt-and-braces
-- second poller for the pilot, where a paused free-tier project is a real risk
-- (TECH.md §7.0 gotcha 1).
-- ---------------------------------------------------------------------------

do $$
begin
  begin
    create extension if not exists pg_cron;
    perform cron.schedule('appreciation-vault-tick', '* * * * *',
                          $cron$select app.tick('pg_cron', 50)$cron$);
    raise notice 'pg_cron scheduled: appreciation-vault-tick';
  exception when others then
    raise notice 'pg_cron not available (%); the external worker must poll app.tick()',
      sqlstate;
  end;
end;
$$;

-- ---------------------------------------------------------------------------
-- 7. Privileges
--
-- Nothing here is reachable by anon or authenticated. The scheduler is
-- service_role territory: schema app has no USAGE for anon/authenticated
-- beyond the four policy helpers granted in 0002, and app.scheduled_jobs is
-- outside `public` so PostgREST never sees it at all.
-- ---------------------------------------------------------------------------

-- NOTE: authenticated is deliberately absent from this revoke. 0002 grants
-- EXECUTE on exactly four policy helpers in this schema, and RLS policy
-- expressions are evaluated with the privileges of the QUERYING role — revoking
-- them here would make every policy on every table raise instead of filter.
revoke all on all functions in schema app from public, anon;
revoke all on all tables in schema app from public, anon, authenticated;

-- re-affirmed, so this file is safe to re-run against an existing database
grant execute on function app.current_person_id()        to authenticated;
grant execute on function app.owns_vault(uuid)           to authenticated;
grant execute on function app.organizes_collection(uuid) to authenticated;
grant execute on function app.person_visible(uuid)       to authenticated;

grant usage on schema app to service_role;
grant all on all tables in schema app to service_role;
grant usage, select on all sequences in schema app to service_role;
grant execute on all functions in schema app to service_role;

grant execute on function public.schedule_reveal(uuid) to authenticated;
grant execute on function public.mark_collection_paid(uuid, text, text, text, bigint)
  to service_role;
