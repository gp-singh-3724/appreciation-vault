\set ON_ERROR_STOP on
\pset tuples_only on

-- ============================================================================
-- 03_free_scheduling.sql — booking a reveal is free (0009), and the ACL class
-- check that the old payment gate's bug taught us stays.
--
--   TEST 10  The product is free. mark_collection_paid and the six payment
--            columns no longer exist, and a collection that nobody paid for
--            can be scheduled by its organizer; the booked job then reveals it
--            through the scheduler's own dispatch (app.run_job), not by
--            calling execute_reveal by hand.
--   TEST 11  create_collection exists, authenticated only.
--   TEST 12  No unintended SECURITY DEFINER function is anon-executable. This
--            is the class of bug 0005 §1 fixed; the instance is gone, the
--            class check is not.
-- ============================================================================

-- TEST 10a: payments are removed, not dormant. No RPC, no columns.
do $$
declare v_cols text;
begin
  if exists (select 1 from pg_proc
              where proname = 'mark_collection_paid'
                and pronamespace = 'public'::regnamespace) then
    raise exception 'TEST 10a FAIL: mark_collection_paid still exists';
  end if;
  select string_agg(a.attname, ', ') into v_cols
    from pg_attribute a
   where a.attrelid = 'public.collection'::regclass
     and a.attnum > 0 and not a.attisdropped
     and a.attname in ('paid', 'paid_at', 'currency', 'amount_minor',
                       'payment_provider', 'payment_ref');
  if v_cols is not null then
    raise exception 'TEST 10a FAIL: payment columns still on collection: %', v_cols;
  end if;
  if exists (select 1 from pg_constraint
              where conrelid = 'public.collection'::regclass
                and conname = 'collection_paid_shape') then
    raise exception 'TEST 10a FAIL: collection_paid_shape constraint still exists';
  end if;
  raise notice 'TEST 10a PASS: no mark_collection_paid, no payment columns, no paid-shape constraint';
end $$;

-- TEST 10b: a collection with no payment — there is nothing to pay — is
-- scheduled by its organizer. Same fixture shape as tests/0001 TEST 4:
-- organizer a002 (auth 2222…), recipient a001, vault b001.
do $$
declare
  v_coll   uuid;
  v_secret text;
  v_item   uuid;
begin
  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, reveal_local_date, reveal_local_time, reveal_timezone, state)
  values ('aaaaaaaa-0000-0000-0000-00000000a002',
          'aaaaaaaa-0000-0000-0000-00000000a001',
          'bbbbbbbb-0000-0000-0000-00000000b001',
          'birthday', current_date + 14, '09:00', 'Asia/Kolkata', 'collecting')
  returning id into v_coll;
  v_secret := app.mint_secret();
  insert into public.collection_link (collection_id, token_hash)
  values (v_coll, app.hash_secret(v_secret));
  v_item := (public.submit_contribution(v_secret, 'anchor.showed_up',
               'scheduled for free', 'nobody paid and nobody should', 'Friend 10')
             ->> 'item_id')::uuid;
  -- Moderation before reveal is unchanged: approve, so the reveal has
  -- something to deliver.
  update public.item set moderation_state = 'approved' where id = v_item;
  perform set_config('av.t10_coll', v_coll::text, false);
  perform set_config('av.t10_item', v_item::text, false);
end $$;

set role authenticated;
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare
  v_coll      uuid := current_setting('av.t10_coll')::uuid;
  v           jsonb;
  v_reveal_at timestamptz;
  v_state     public.collection_state;
begin
  v := public.schedule_reveal(v_coll);
  if (v ->> 'job_id') is null then
    raise exception 'TEST 10b FAIL: schedule_reveal booked no job: %', v;
  end if;
  select reveal_at, state into v_reveal_at, v_state from public.collection where id = v_coll;
  if v_state <> 'scheduled' then
    raise exception 'TEST 10b FAIL: collection is % after scheduling', v_state;
  end if;
  -- The other rules survive: booked at the intent-derived instant, held past
  -- the end of the recipient's local day (TECH.md §7.1 rules 2 and 3).
  if (v ->> 'run_at')::timestamptz <> v_reveal_at then
    raise exception 'TEST 10b FAIL: job run_at % is not reveal_at %', v ->> 'run_at', v_reveal_at;
  end if;
  if (v ->> 'not_after')::timestamptz <> (((current_date + 15)::timestamp
        at time zone 'Asia/Kolkata') - interval '1 microsecond') then
    raise exception 'TEST 10b FAIL: not_after % is not the end of the recipient''s local day', v ->> 'not_after';
  end if;
  perform set_config('av.t10_job', v ->> 'job_id', false);
  raise notice 'TEST 10b PASS: an unpaid collection is scheduled; job % at % holds until %',
    v ->> 'job_id', v ->> 'run_at', v ->> 'not_after';
end $$;
reset role;

-- TEST 10c: the booked job fires the reveal through the scheduler's dispatch.
do $$
declare
  v_coll  uuid   := current_setting('av.t10_coll')::uuid;
  v_item  uuid   := current_setting('av.t10_item')::uuid;
  v_job   bigint := current_setting('av.t10_job')::bigint;
  v_type  text;
  v_state app.job_state;
  v       jsonb;
begin
  select job_type, state into v_type, v_state from app.scheduled_jobs where id = v_job;
  if v_type is distinct from 'reveal' or v_state is distinct from 'pending' then
    raise exception 'TEST 10c FAIL: job % is % / %', v_job, v_type, v_state;
  end if;
  v := app.run_job(v_job);
  if (v ->> 'handled')::boolean is not true
     or (v -> 'result' ->> 'revealed')::int <> 1
     or (v -> 'result' ->> 'outstanding')::int <> 0 then
    raise exception 'TEST 10c FAIL: run_job reported %', v;
  end if;
  if (select state from public.collection where id = v_coll) <> 'revealed' then
    raise exception 'TEST 10c FAIL: collection did not reach revealed';
  end if;
  if (select revealed_at from public.item where id = v_item) is null then
    raise exception 'TEST 10c FAIL: the approved message was not revealed';
  end if;
  raise notice 'TEST 10c PASS: the free reveal fired through app.run_job and delivered the message';
end $$;

-- TEST 11: create_collection exists and is callable by an authenticated
-- organiser but not by anon.
do $$
declare p oid;
begin
  select oid into p from pg_proc where proname='create_collection'
    and pronamespace='public'::regnamespace;
  if p is null then raise exception 'create_collection MISSING — /o/new cannot work'; end if;
  if has_function_privilege('anon', p, 'EXECUTE') then
    raise exception 'anon can create collections'; end if;
  if not has_function_privilege('authenticated', p, 'EXECUTE') then
    raise exception 'authenticated cannot create collections'; end if;
  raise notice 'TEST 11 create_collection exists, authenticated only: PASS';
end $$;

-- TEST 12: no OTHER security-definer public function is left executable by
-- PUBLIC. This is the class of bug, not just the one instance.
do $$
declare leaky text;
begin
  select string_agg(p.oid::regprocedure::text, ', ') into leaky
    from pg_proc p
   where p.pronamespace='public'::regnamespace
     and p.prosecdef
     and has_function_privilege('anon', p.oid, 'EXECUTE')
     -- The allowlist is exactly the contributor surface: a contributor never
     -- authenticates (STRATEGY.md §4), so these four MUST be anon-executable.
     -- Anything else appearing here is a new instance of the class of bug
     -- 0005 §1 fixed (a definer function left executable by PUBLIC, which at
     -- the time let anyone with the publishable key unlock scheduling), and
     -- should fail this test.
     -- revoke_by_receipt is here because a contributor withdraws their own
     -- upload with the receipt secret submit_contribution issued, and a
     -- contributor never authenticates. The function verifies the receipt (or
     -- vault ownership) itself and answers 42501 to everything else; tests/04
     -- exercises both refusals.
     and p.proname not in ('submit_contribution','collection_preview',
                           'revoke_by_receipt','create_collection_link');
  if leaky is not null then
    raise exception 'SECURITY DEFINER functions executable by anon: %', leaky;
  end if;
  raise notice 'TEST 12 no unintended definer function is anon-executable: PASS';
end $$;
