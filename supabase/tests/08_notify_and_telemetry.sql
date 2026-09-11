\set ON_ERROR_STOP on
\pset tuples_only on

-- ============================================================================
-- 08_notify_and_telemetry.sql — migration 0012.
--
--   TEST 30  A reveal enqueues nothing it cannot run. The reveal of a
--            collection WITH outstanding moderation — the case that used to
--            enqueue two unrunnable rows — leaves public.scheduler_health's
--            due_now and overdue exactly where they were, records the
--            outstanding fact on the collection row where the organizer's
--            screens read it, and still delivers the approved message.
--            No notify.% row exists anywhere, live or dead.
--   TEST 31  A job type nothing can run cannot be enqueued (22023), and every
--            live row in the queue is a type app.tick actually claims. This is
--            the recurrence alarm: the 0012 defect was not two bad names, it
--            was that an unrunnable row could be created at all.
--   TEST 32  surfacing_event.outcome is the public.surfacing_outcome enum with
--            exactly SurfacingOutcome's four labels, the vault owner can write
--            `next` (the value the reader emits on every forward move, which
--            the server used to reject with a 400), a value outside the enum is
--            refused, and no column on the table records WHY something was
--            surfaced.
-- ============================================================================

-- ── TEST 30 ────────────────────────────────────────────────────────────────
-- Fixture: a collection of the ordinary shape — organizer a002, recipient a001,
-- vault b001 — with two contributions, one approved and one left pending, so
-- the reveal takes the outstanding-moderation branch.
do $$
declare
  v_coll   uuid;
  v_secret text;
  v_keep   uuid;
  v_hold   uuid;
begin
  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, reveal_local_date, reveal_local_time, reveal_timezone, state)
  values ('aaaaaaaa-0000-0000-0000-00000000a002',
          'aaaaaaaa-0000-0000-0000-00000000a001',
          'bbbbbbbb-0000-0000-0000-00000000b001',
          'birthday', current_date + 21, '09:00', 'Asia/Kolkata', 'collecting')
  returning id into v_coll;
  v_secret := app.mint_secret();
  insert into public.collection_link (collection_id, token_hash)
  values (v_coll, app.hash_secret(v_secret));

  v_keep := (public.submit_contribution(v_secret, 'anchor.showed_up',
               'You sat with me in the corridor all night', 'I was not alone',
               'Friend 30a') ->> 'item_id')::uuid;
  v_hold := (public.submit_contribution(v_secret, 'anchor.showed_up',
               'You drove me home from the station in the rain', 'Small and not small',
               'Friend 30b') ->> 'item_id')::uuid;
  update public.item set moderation_state = 'approved' where id = v_keep;

  perform set_config('av.t30_coll', v_coll::text, false);
  perform set_config('av.t30_keep', v_keep::text, false);
  perform set_config('av.t30_hold', v_hold::text, false);
end $$;

-- The organizer books it, which is also the live check that app.enqueue_job's
-- new guard does not refuse the one job type the product depends on.
set role authenticated;
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.schedule_reveal(current_setting('av.t30_coll')::uuid);
  if (v ->> 'job_id') is null then
    raise exception 'TEST 30 FAIL: schedule_reveal booked no job after 0012: %', v;
  end if;
  perform set_config('av.t30_job', v ->> 'job_id', false);
end $$;
reset role;

-- 30a: the reveal itself. Read immediately before and after, so the assertion is
-- a delta and cannot be perturbed by the heartbeat and maintenance jobs the seed
-- and pg_cron leave in the queue. The delta is stated as "no job that was not
-- already due became due" rather than "the number is equal", because the other
-- poller may legitimately complete a row mid-transaction; every row IT enqueues
-- is future-dated (+5 minutes or tomorrow), so it can never add a due one.
do $$
declare
  v_coll    uuid := current_setting('av.t30_coll')::uuid;
  v_due_ids bigint[];
  v_new_due bigint[];
  v_before  jsonb;
  v_after   jsonb;
  v_res     jsonb;
  v_notify  integer;
  v_new     integer;
begin
  select coalesce(array_agg(id), array[]::bigint[]) into v_due_ids
    from app.scheduled_jobs where state = 'pending' and run_at <= now();
  v_before := public.scheduler_health();
  v_res    := app.execute_reveal(v_coll);
  v_after  := public.scheduler_health();
  select coalesce(array_agg(id), array[]::bigint[]) into v_new_due
    from app.scheduled_jobs
   where state = 'pending' and run_at <= now() and not (id = any (v_due_ids));

  if (v_res ->> 'revealed')::int <> 1 or (v_res ->> 'outstanding')::int <> 1 then
    raise exception 'TEST 30a FAIL: execute_reveal reported %', v_res;
  end if;

  -- The whole point. Before 0012 this reveal created notify.reveal and
  -- notify.moderation_outstanding, both pending with run_at in the past and no
  -- not_after for app.sweep_not_after to reach, so both counters rose forever.
  if array_length(v_new_due, 1) is not null then
    raise exception 'TEST 30a FAIL: the reveal made job(s) % due', v_new_due;
  end if;
  if (v_after ->> 'due_now')::int > (v_before ->> 'due_now')::int then
    raise exception 'TEST 30a FAIL: due_now rose % -> % across one reveal',
      v_before ->> 'due_now', v_after ->> 'due_now';
  end if;
  if (v_after ->> 'overdue')::int > (v_before ->> 'overdue')::int then
    raise exception 'TEST 30a FAIL: overdue rose % -> % across one reveal',
      v_before ->> 'overdue', v_after ->> 'overdue';
  end if;

  select count(*) into v_notify from app.scheduled_jobs where job_type like 'notify.%';
  if v_notify <> 0 then
    raise exception 'TEST 30a FAIL: % notify.%% job row(s) exist', v_notify;
  end if;

  -- And nothing else was enqueued in their place, runnable or not: the only
  -- live row for this collection is the reveal job booked above.
  select count(*) into v_new from app.scheduled_jobs
   where (payload ->> 'collection_id') = v_coll::text
     and state in ('pending', 'claimed', 'needs_attention');
  if v_new <> 1 then
    raise exception 'TEST 30a FAIL: % live job rows for the collection, expected 1', v_new;
  end if;

  raise notice 'TEST 30a PASS: a reveal with outstanding moderation enqueues nothing; due_now and overdue unmoved at %, %',
    v_after ->> 'due_now', v_after ->> 'overdue';
end $$;

-- 30b: the birthday still happened, and the outstanding fact is still recorded
-- — on the collection row, which rides sync_pull, rather than in a queue row
-- nothing could read.
do $$
declare
  v_coll  uuid := current_setting('av.t30_coll')::uuid;
  v_keep  uuid := current_setting('av.t30_keep')::uuid;
  v_hold  uuid := current_setting('av.t30_hold')::uuid;
  v_state public.collection_state;
  v_out   timestamptz;
begin
  select state, moderation_outstanding_at into v_state, v_out
    from public.collection where id = v_coll;
  if v_state <> 'revealed' then
    raise exception 'TEST 30b FAIL: collection is %', v_state;
  end if;
  if v_out is null then
    raise exception 'TEST 30b FAIL: moderation_outstanding_at was not stamped';
  end if;
  if (select revealed_at from public.item where id = v_keep) is null then
    raise exception 'TEST 30b FAIL: the approved message was not revealed';
  end if;
  if (select revealed_at from public.item where id = v_hold) is not null then
    raise exception 'TEST 30b FAIL: a pending message was revealed';
  end if;
  -- Late approval still delivers, so "outstanding" never means "lost".
  update public.item set moderation_state = 'approved' where id = v_hold;
  if (select revealed_at from public.item where id = v_hold) is null then
    raise exception 'TEST 30b FAIL: a late approval did not reveal its own item';
  end if;
  raise notice 'TEST 30b PASS: approved message revealed, outstanding stamped on the row, late approval delivered';
end $$;

-- ── TEST 31 ────────────────────────────────────────────────────────────────
do $$
declare
  v_known text[] := app.known_job_types();
  v_bad   integer;
  v_n     integer;
begin
  -- 31a: the two names that used to rot in the queue, and the one that will
  -- exist when organizer email lands, are all refused until something claims
  -- them.
  begin
    perform app.enqueue_job('notify.reveal', 'guard:1', clock_timestamp());
    raise exception 'TEST 31 FAIL: notify.reveal was enqueued';
  exception when sqlstate '22023' then null; end;
  begin
    perform app.enqueue_job('notify.moderation_outstanding', 'guard:2', clock_timestamp());
    raise exception 'TEST 31 FAIL: notify.moderation_outstanding was enqueued';
  exception when sqlstate '22023' then null; end;
  begin
    perform app.enqueue_job('email.organizer_reveal', 'guard:3', clock_timestamp());
    raise exception 'TEST 31 FAIL: an unregistered email job type was enqueued';
  exception when sqlstate '22023' then null; end;

  select count(*) into v_bad from app.scheduled_jobs where dedupe_key like 'guard:%';
  if v_bad <> 0 then
    raise exception 'TEST 31 FAIL: a refused enqueue left % row(s) behind', v_bad;
  end if;

  -- 31b: the worker claims nothing in Stage 1, so known == internal. If that
  -- ever stops being true, the worker must have grown a claim path first.
  if v_known <> app.internal_job_types() then
    raise exception 'TEST 31 FAIL: known_job_types % is not internal_job_types %',
      v_known, app.internal_job_types();
  end if;
  if array_length(app.worker_job_types(), 1) is not null then
    raise exception 'TEST 31 FAIL: worker_job_types is not empty: %', app.worker_job_types();
  end if;

  -- 31c: nothing currently in the queue is unrunnable. The original defect is
  -- visible exactly here, and so would its successor be.
  select count(*) into v_n from app.scheduled_jobs
   where state in ('pending', 'claimed', 'needs_attention')
     and not (job_type = any (v_known));
  if v_n <> 0 then
    raise exception 'TEST 31 FAIL: % live job row(s) of a type nothing claims', v_n;
  end if;

  raise notice 'TEST 31 PASS: unrunnable job types refused (22023), queue holds only claimable types %', v_known;
end $$;

-- ── TEST 32 ────────────────────────────────────────────────────────────────
do $$
declare
  v_labels text[];
  v_type   text;
begin
  select array_agg(e.enumlabel::text order by e.enumsortorder) into v_labels
    from pg_enum e where e.enumtypid = 'public.surfacing_outcome'::regtype;
  if v_labels is distinct from array['shown', 'opened', 'dismissed', 'next'] then
    raise exception 'TEST 32a FAIL: surfacing_outcome labels are %', v_labels;
  end if;

  select format_type(a.atttypid, a.atttypmod) into v_type
    from pg_attribute a
   where a.attrelid = 'public.surfacing_event'::regclass and a.attname = 'outcome';
  if v_type <> 'surfacing_outcome' then
    raise exception 'TEST 32a FAIL: outcome is typed %', v_type;
  end if;
  if exists (select 1 from pg_constraint
              where conrelid = 'public.surfacing_event'::regclass
                and conname = 'surfacing_event_outcome_check') then
    raise exception 'TEST 32a FAIL: the old text check constraint is still there';
  end if;

  -- No dimension on this table may record WHY a row was surfaced
  -- (STRATEGY.md §3 decision 9: "No detection, ever").
  if exists (select 1 from pg_attribute a
              where a.attrelid = 'public.surfacing_event'::regclass
                and a.attnum > 0 and not a.attisdropped
                and a.attname in ('trigger', 'reason', 'context', 'source', 'entry_point')) then
    raise exception 'TEST 32a FAIL: surfacing_event grew a why-it-surfaced column';
  end if;

  raise notice 'TEST 32a PASS: outcome is the 4-label surfacing_outcome enum, old check gone, no trigger/reason column';
end $$;

-- 32b: the vault owner writes the outcome the reader actually emits. Under
-- `authenticated` with RLS and the column-level INSERT grant, which is the path
-- SupabasePush takes through PostgREST — and which returned 400 for every
-- forward move before 0012.
set role authenticated;
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false) \g /dev/null
do $$
declare
  v_vault uuid := 'bbbbbbbb-0000-0000-0000-00000000b001';
  v_item  uuid;
  v_ev    uuid := gen_random_uuid();
  v_n     integer;
begin
  select id into v_item from public.item where vault_id = v_vault order by created_at limit 1;

  insert into public.surfacing_event (vault_id, item_id, channel, outcome, occurred_at, client_event_id)
  values (v_vault, v_item, 'in_app', 'next', clock_timestamp(), v_ev);

  select count(*) into v_n from public.surfacing_event
   where client_event_id = v_ev and outcome = 'next';
  if v_n <> 1 then
    raise exception 'TEST 32b FAIL: the next event did not land';
  end if;

  -- And the enum is still a boundary: anything outside it is refused by the
  -- type itself (22P02), not by a constraint someone can forget to widen.
  begin
    insert into public.surfacing_event (vault_id, channel, outcome, client_event_id)
    values (v_vault, 'in_app', 'moment_of_need', gen_random_uuid());
    raise exception 'TEST 32b FAIL: an outcome outside the enum was accepted';
  exception when sqlstate '22P02' then null; end;

  raise notice 'TEST 32b PASS: the vault owner wrote outcome=next through RLS and the column grant; an unknown label is 22P02';
end $$;
reset role;
