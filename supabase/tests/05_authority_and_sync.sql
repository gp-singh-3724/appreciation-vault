-- ============================================================================
-- 05_authority_and_sync.sql — regression tests for 0008 §3, §4, §5 and §7.
--
--   TEST 16  Organizer authority ends at the reveal (FEATURES.md §4.6): the
--            organizer's SELECT sees no revealed item, moderate_item refuses to
--            change one, open_for_moderation returns none — while a message
--            still pending after the birthday remains moderatable and is
--            delivered when approved (TECH.md §7.1 rule 4).
--   TEST 17  No authenticated account can INSERT into public.collection; the
--            sanctioned path (create_collection) still works, and the
--            recipient-owns-vault trigger still guards privileged inserts.
--   TEST 18  push_item_fields refuses a stale delta (AV001) and applies a
--            fresh one — the TECH.md §5.2 cause-2 scenario, on the same field.
--   TEST 19  The pg_cron poller of 0004 §6 actually runs on the local stack.
--            (Waits for up to 90 s for the first tick. Skips on a cluster
--            without pg_cron, e.g. run.sh's throwaway.)
--
-- Numbering continues from tests/04 (TEST 15). Bodies are invented fixtures.
-- ============================================================================
\set ON_ERROR_STOP on
\pset pager off
\pset tuples_only on

insert into auth.users (id, email) values
  ('55555555-5555-5555-5555-555555555555', 'organizer05@example.test')
on conflict do nothing;
insert into public.person (id, auth_user_id, display_name, timezone, locale)
values ('aaaaaaaa-0000-0000-0000-00000000a055',
        '55555555-5555-5555-5555-555555555555', 'Organizer05', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id)
values ('bbbbbbbb-0000-0000-0000-00000000b055', 'aaaaaaaa-0000-0000-0000-00000000a055')
on conflict do nothing;

create temporary table t05 (k text primary key, v text);
grant select, insert on t05 to authenticated;

-- ===========================================================================
-- TEST 16 — organizer authority ends at the reveal
--
-- A collection with two contributions. X is approved before the reveal, Y is
-- still pending when the clock fires (rule 4: the birthday happens anyway).
-- ===========================================================================
do $$
declare
  v_coll   uuid;
  v_secret text;
  vx jsonb; vy jsonb; v_n integer;
begin
  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, reveal_local_date, reveal_local_time, reveal_timezone, state)
  values ('aaaaaaaa-0000-0000-0000-00000000a002',
          'aaaaaaaa-0000-0000-0000-00000000a001',
          'bbbbbbbb-0000-0000-0000-00000000b001',
          'birthday', current_date + 3, '09:00', 'Asia/Kolkata', 'collecting')
  returning id into v_coll;
  v_secret := app.mint_secret();
  insert into public.collection_link (collection_id, token_hash)
  values (v_coll, app.hash_secret(v_secret));

  vx := public.submit_contribution(v_secret, 'anchor.showed_up',
          'approved before the birthday', 'x', 'Friend X');
  vy := public.submit_contribution(v_secret, 'anchor.good_at',
          'still pending on the birthday', 'y', 'Friend Y');
  insert into t05 values ('coll', v_coll::text),
                         ('x', vx ->> 'item_id'), ('y', vy ->> 'item_id');

  -- Pre-reveal, the audited moderation decrypt sees both.
  select count(*) into v_n
    from public.open_for_moderation('aaaaaaaa-0000-0000-0000-00000000a002', v_coll);
  if v_n <> 2 then
    raise exception 'TEST 16 setup FAIL: open_for_moderation saw % of 2 before reveal', v_n;
  end if;
end;
$$;

set role authenticated;
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare v_n integer;
begin
  perform public.moderate_item((select v from t05 where k = 'x')::uuid, 'approved');
  -- Pre-reveal the organizer sees both rows: this is the moderation queue.
  select count(*) into v_n from public.item
   where collection_id = (select v from t05 where k = 'coll')::uuid;
  if v_n <> 2 then
    raise exception 'TEST 16 setup FAIL: organizer sees % of 2 before reveal', v_n;
  end if;
end;
$$;
reset role;

do $$
declare v_coll uuid := (select v from t05 where k = 'coll')::uuid; v jsonb;
begin
  perform public.mark_collection_paid(v_coll, 'razorpay', 'ref05', 'INR', 49900);
  update public.collection set state = 'scheduled' where id = v_coll;
  v := app.execute_reveal(v_coll);
  if (v ->> 'revealed')::int <> 1 or (v ->> 'outstanding')::int <> 1 then
    raise exception 'TEST 16 setup FAIL: reveal reported %', v;
  end if;
end;
$$;

-- 16a: post-reveal, the organizer's SELECT returns the pending item and NOT the
-- revealed one.
set role authenticated;
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare v_coll uuid := (select v from t05 where k = 'coll')::uuid; v_n integer; v_revealed integer;
begin
  select count(*), count(*) filter (where revealed_at is not null)
    into v_n, v_revealed
    from public.item where collection_id = v_coll;
  if v_revealed <> 0 then
    raise exception 'TEST 16a FAIL: organizer can read % revealed item(s)', v_revealed;
  end if;
  if v_n <> 1 or not exists (select 1 from public.item
                              where id = (select v from t05 where k = 'y')::uuid) then
    raise exception 'TEST 16a FAIL: organizer sees % rows, expected only the pending one', v_n;
  end if;
  raise notice 'TEST 16a PASS: organizer select returns zero revealed rows, still sees the pending one';
end;
$$;

-- 16b: moderating the revealed item is refused; a replay of its current state
-- is a harmless no-op.
do $$
declare v_x uuid := (select v from t05 where k = 'x')::uuid; v jsonb;
begin
  begin
    perform public.moderate_item(v_x, 'rejected');
    raise exception 'TEST 16b FAIL: a revealed item was rejected by the organizer';
  exception when sqlstate '42501' then null; end;
  begin
    perform public.moderate_item(v_x, 'pending');
    raise exception 'TEST 16b FAIL: a revealed item was un-approved by the organizer';
  exception when sqlstate '42501' then null; end;
  v := public.moderate_item(v_x, 'approved');
  if (v ->> 'replayed')::boolean is not true or (v ->> 'removed')::boolean then
    raise exception 'TEST 16b FAIL: replayed approval reported %', v;
  end if;
  raise notice 'TEST 16b PASS: reject/un-approve of a revealed item refused (42501); replay is a no-op';
end;
$$;
reset role;

do $$
declare v_x uuid := (select v from t05 where k = 'x')::uuid; v_row public.item%rowtype;
begin
  select * into v_row from public.item where id = v_x;
  if v_row.id is null then
    raise exception 'TEST 16b FAIL: the revealed item is GONE from the vault';
  end if;
  if v_row.moderation_state <> 'approved' or v_row.revealed_at is null then
    raise exception 'TEST 16b FAIL: item state moved to % / %', v_row.moderation_state, v_row.revealed_at;
  end if;
  if exists (select 1 from public.tombstone where entity = 'item' and entity_id = v_x) then
    raise exception 'TEST 16b FAIL: a tombstone was written for the revealed item';
  end if;
  raise notice 'TEST 16c PASS: the revealed message is intact, approved, no tombstone';
end;
$$;

-- 16d: rule 4 survives the gate — the pending item is still the organizer's to
-- approve, and approving it delivers it. After that they see nothing at all.
set role authenticated;
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare v_y uuid := (select v from t05 where k = 'y')::uuid; v_n integer;
begin
  perform public.moderate_item(v_y, 'approved');
  select count(*) into v_n from public.item
   where collection_id = (select v from t05 where k = 'coll')::uuid;
  if v_n <> 0 then
    raise exception 'TEST 16d FAIL: organizer still sees % row(s) once everything is revealed', v_n;
  end if;
  begin
    perform public.moderate_item(v_y, 'rejected');
    raise exception 'TEST 16d FAIL: the late-approved item could be rejected afterwards';
  exception when sqlstate '42501' then null; end;
end;
$$;
reset role;

do $$
declare v_y uuid := (select v from t05 where k = 'y')::uuid; v_n integer;
begin
  if (select revealed_at from public.item where id = v_y) is null then
    raise exception 'TEST 16d FAIL: the late approval was not delivered';
  end if;
  select count(*) into v_n
    from public.open_for_moderation('aaaaaaaa-0000-0000-0000-00000000a002',
                                    (select v from t05 where k = 'coll')::uuid);
  if v_n <> 0 then
    raise exception 'TEST 16d FAIL: open_for_moderation still opens % revealed body/bodies', v_n;
  end if;
  raise notice 'TEST 16d PASS: late approval delivered; organizer select and open_for_moderation both 0 rows';
end;
$$;

-- 16e: and the recipient reads both — it is their vault.
set role authenticated;
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false) \g /dev/null
do $$
declare v_n integer;
begin
  select count(*) into v_n from public.item
   where collection_id = (select v from t05 where k = 'coll')::uuid;
  if v_n <> 2 then
    raise exception 'TEST 16e FAIL: recipient reads % of 2', v_n;
  end if;
  raise notice 'TEST 16e PASS: the recipient reads both messages';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 17 — no direct INSERT into collection
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '55555555-5555-5555-5555-555555555555', false) \g /dev/null
do $$
begin
  -- Perfectly self-consistent (own person, own vault) and STILL refused: the
  -- path itself is gone, not just the cross-tenant case.
  begin
    insert into public.collection (
      organizer_person_id, recipient_person_id, recipient_vault_id,
      occasion, reveal_local_date, reveal_local_time, reveal_timezone, surprise)
    values ('aaaaaaaa-0000-0000-0000-00000000a055',
            'aaaaaaaa-0000-0000-0000-00000000a055',
            'bbbbbbbb-0000-0000-0000-00000000b055',
            'birthday', current_date + 30, '09:00', 'Asia/Kolkata', false);
    raise exception 'TEST 17a FAIL: authenticated inserted a collection directly';
  exception when insufficient_privilege then null; end;
  -- ...and the attack shape: into someone else's vault whose ids are known.
  begin
    insert into public.collection (
      organizer_person_id, recipient_person_id, recipient_vault_id,
      occasion, reveal_local_date, reveal_local_time, reveal_timezone, surprise)
    values ('aaaaaaaa-0000-0000-0000-00000000a055',
            'aaaaaaaa-0000-0000-0000-00000000a001',
            'bbbbbbbb-0000-0000-0000-00000000b001',
            'birthday', current_date + 30, '09:00', 'Asia/Kolkata', true);
    raise exception 'TEST 17a FAIL: authenticated opened a collection into another vault';
  exception when insufficient_privilege then null; end;
  raise notice 'TEST 17a PASS: direct INSERT on collection is refused (42501), own vault or not';
end;
$$;

-- 17b: the sanctioned path still works and mints its own vault.
do $$
declare v_id uuid; v_vault uuid;
begin
  v_id := public.create_collection('Recipient05', 'Asia/Kolkata', 'en', 'birthday',
                                   current_date + 30, '09:00', null, true);
  select recipient_vault_id into v_vault from public.collection where id = v_id;
  if v_vault is null or v_vault in ('bbbbbbbb-0000-0000-0000-00000000b001',
                                    'bbbbbbbb-0000-0000-0000-00000000b055') then
    raise exception 'TEST 17b FAIL: create_collection returned vault %', v_vault;
  end if;
  raise notice 'TEST 17b PASS: create_collection still works and mints a fresh vault';
end;
$$;
reset role;

-- 17c: grant and policy are both gone, and the trigger still guards the
-- privileged path (the invariant tests/0001 TEST 2 used to check via RLS).
do $$
declare v_cols text;
begin
  if has_table_privilege('authenticated', 'public.collection', 'INSERT') then
    raise exception 'TEST 17c FAIL: authenticated still holds table INSERT on collection';
  end if;
  select string_agg(a.attname, ', ') into v_cols
    from pg_attribute a
   where a.attrelid = 'public.collection'::regclass and a.attnum > 0 and not a.attisdropped
     and has_column_privilege('authenticated', 'public.collection', a.attname, 'INSERT');
  if v_cols is not null then
    raise exception 'TEST 17c FAIL: authenticated still holds column INSERT on: %', v_cols;
  end if;
  if exists (select 1 from pg_policy where polrelid = 'public.collection'::regclass
              and polcmd = 'a') then
    raise exception 'TEST 17c FAIL: an INSERT policy still exists on collection';
  end if;
  begin
    insert into public.collection (
      organizer_person_id, recipient_person_id, recipient_vault_id,
      occasion, reveal_local_date, reveal_local_time, reveal_timezone, surprise)
    values ('aaaaaaaa-0000-0000-0000-00000000a055',
            'aaaaaaaa-0000-0000-0000-00000000a055',
            'bbbbbbbb-0000-0000-0000-00000000b001',   -- not a055's vault
            'birthday', current_date + 30, '09:00', 'Asia/Kolkata', false);
    raise exception 'TEST 17c FAIL: the privileged path accepted a cross-tenant collection';
  exception when sqlstate '23514' then null; end;
  raise notice 'TEST 17c PASS: no grant, no policy; trigger still refuses cross-tenant (23514)';
end;
$$;

-- ===========================================================================
-- TEST 18 — push_item_fields honours what the client observed
--
-- Device A (up to date) hides an item. Device B, holding a coalesced un-hide
-- made against the older row, pushes it. Before 0008 the hide was reverted.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false) \g /dev/null
do $$
declare v_item uuid; v_s1 timestamptz;
begin
  select id, updated_at into v_item, v_s1 from public.item
   where vault_id = 'bbbbbbbb-0000-0000-0000-00000000b001'
     and authored_by_owner and revealed_at is not null
   order by created_at limit 1;
  if v_item is null then raise exception 'TEST 18 setup FAIL: no owner item in the seed'; end if;
  insert into t05 values ('p_item', v_item::text), ('p_s1', v_s1::text);
end;
$$;

-- 18a: the blind two-argument shape is gone.
do $$
begin
  begin
    perform public.push_item_fields((select v from t05 where k = 'p_item')::uuid,
                                    '{"visibility":"normal"}'::jsonb);
    raise exception 'TEST 18a FAIL: the observed_at-less shape still exists';
  exception when undefined_function then null; end;
  begin
    perform public.push_item_fields((select v from t05 where k = 'p_item')::uuid,
                                    '{"visibility":"normal"}'::jsonb, null);
    raise exception 'TEST 18a FAIL: a null observed_at was accepted';
  exception when sqlstate '22023' then null; end;
  raise notice 'TEST 18a PASS: push without observed_at fails (42883 / 22023)';
end;
$$;

-- 18b: device A, fresh, hides. The returned stamp is the new updated_at.
do $$
declare v_item uuid := (select v from t05 where k = 'p_item')::uuid;
        v_s1 timestamptz := (select v from t05 where k = 'p_s1')::timestamptz;
        v jsonb; v_s2 timestamptz;
begin
  v := public.push_item_fields(v_item, '{"visibility":"hidden"}'::jsonb, v_s1);
  v_s2 := (v ->> 'updated_at')::timestamptz;
  if v_s2 is null or v_s2 <= v_s1 then
    raise exception 'TEST 18b FAIL: returned stamp % is not newer than %', v_s2, v_s1;
  end if;
  if (select visibility from public.item where id = v_item) <> 'hidden' then
    raise exception 'TEST 18b FAIL: the hide did not apply';
  end if;
  if (select updated_at from public.item where id = v_item) <> v_s2 then
    raise exception 'TEST 18b FAIL: returned stamp differs from the row''s updated_at';
  end if;
  insert into t05 values ('p_s2', v_s2::text);
  raise notice 'TEST 18b PASS: fresh push applied; new stamp returned';
end;
$$;

-- 18c: device B's coalesced un-hide, observed against the OLD row: refused
-- with AV001, and the hide stands. Also a stamp one microsecond short — the
-- shape a millisecond-rounding client would send — is stale.
do $$
declare v_item uuid := (select v from t05 where k = 'p_item')::uuid;
        v_s1 timestamptz := (select v from t05 where k = 'p_s1')::timestamptz;
        v_s2 timestamptz := (select v from t05 where k = 'p_s2')::timestamptz;
begin
  begin
    perform public.push_item_fields(v_item, '{"visibility":"normal"}'::jsonb, v_s1);
    raise exception 'TEST 18c FAIL: a stale un-hide reverted a newer hide';
  exception when sqlstate 'AV001' then null; end;
  begin
    perform public.push_item_fields(v_item, '{"visibility":"normal"}'::jsonb,
                                    v_s2 - interval '1 microsecond');
    raise exception 'TEST 18c FAIL: a stamp 1µs short was treated as fresh';
  exception when sqlstate 'AV001' then null; end;
  if (select visibility from public.item where id = v_item) <> 'hidden' then
    raise exception 'TEST 18c FAIL: a refused push changed the row';
  end if;
  if (select updated_at from public.item where id = v_item) <> v_s2 then
    raise exception 'TEST 18c FAIL: a refused push re-stamped the row';
  end if;
  raise notice 'TEST 18c PASS: stale push refused (AV001), the hide stands, no re-stamp';
end;
$$;

-- 18d: a fresh push of a DIFFERENT field is a field-delta: it applies and
-- leaves the hide alone.
do $$
declare v_item uuid := (select v from t05 where k = 'p_item')::uuid;
        v_s2 timestamptz := (select v from t05 where k = 'p_s2')::timestamptz;
        v jsonb; v_vis public.item_visibility; v_printable boolean;
begin
  v := public.push_item_fields(v_item, '{"consent_printable":false}'::jsonb, v_s2);
  -- named columns, not *: receipt_token_hash is in nobody's SELECT grant
  select visibility, consent_printable into v_vis, v_printable
    from public.item where id = v_item;
  if v_printable or v_vis <> 'hidden' then
    raise exception 'TEST 18d FAIL: row is visibility=% printable=%', v_vis, v_printable;
  end if;
  if (v ->> 'updated_at')::timestamptz <= v_s2 then
    raise exception 'TEST 18d FAIL: stamp did not advance';
  end if;
  raise notice 'TEST 18d PASS: fresh delta on another field applied, hide untouched';
end;
$$;

-- 18e: an item the caller cannot see is P0002 — for a stranger on a real row
-- and for the owner on a row that does not exist.
select set_config('request.jwt.claim.sub', '55555555-5555-5555-5555-555555555555', false) \g /dev/null
do $$
begin
  begin
    perform public.push_item_fields((select v from t05 where k = 'p_item')::uuid,
                                    '{"visibility":"normal"}'::jsonb, clock_timestamp());
    raise exception 'TEST 18e FAIL: a stranger''s push did not raise';
  exception when no_data_found then null; end;
end;
$$;
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false) \g /dev/null
do $$
begin
  begin
    perform public.push_item_fields(gen_random_uuid(),
                                    '{"visibility":"normal"}'::jsonb, clock_timestamp());
    raise exception 'TEST 18e FAIL: a push to a missing row did not raise';
  exception when no_data_found then null; end;
  raise notice 'TEST 18e PASS: invisible or missing row is P0002 (client: NOT_FOUND)';
end;
$$;
reset role;

-- the stranger's refused push left the hide alone
do $$
begin
  if (select visibility from public.item where id = (select v from t05 where k = 'p_item')::uuid)
     <> 'hidden' then
    raise exception 'TEST 18e FAIL: the stranger''s push changed the row';
  end if;
end;
$$;

-- ===========================================================================
-- TEST 19 — pg_cron really ticks on the local stack
-- ===========================================================================
do $$
declare
  v_jobid   bigint;
  v_cmd     text;
  v_runs    integer := 0;
  v_failed  integer := 0;
  v_waited  integer := 0;
  v_hb      timestamptz;
begin
  if not exists (select 1 from pg_extension where extname = 'pg_cron') then
    raise notice 'TEST 19 SKIPPED: pg_cron is not installed on this cluster (worker is the only poller here)';
    return;
  end if;

  select jobid, command into v_jobid, v_cmd from cron.job
   where jobname = 'appreciation-vault-tick' and active;
  if v_jobid is null then
    raise exception 'TEST 19 FAIL: appreciation-vault-tick is not registered in cron.job';
  end if;
  if v_cmd not like '%app.tick(%' then
    raise exception 'TEST 19 FAIL: the tick job runs % not app.tick', v_cmd;
  end if;
  if not exists (select 1 from cron.job where jobname = 'appreciation-vault-cron-prune' and active) then
    raise exception 'TEST 19 FAIL: the run-detail prune job is not registered';
  end if;

  -- The schedule is every minute and the database was reset moments ago;
  -- wait for the first run to be recorded.
  loop
    select count(*) filter (where status = 'succeeded'),
           count(*) filter (where status = 'failed')
      into v_runs, v_failed
      from cron.job_run_details where jobid = v_jobid;
    exit when v_runs > 0 or v_failed > 0 or v_waited >= 90;
    perform pg_sleep(5);
    v_waited := v_waited + 5;
  end loop;

  if v_failed > 0 then
    raise exception 'TEST 19 FAIL: % failed run(s) of app.tick under pg_cron: %', v_failed,
      (select return_message from cron.job_run_details
        where jobid = v_jobid and status = 'failed' order by runid desc limit 1);
  end if;
  if v_runs = 0 then
    raise exception 'TEST 19 FAIL: no pg_cron run of app.tick recorded after % s', v_waited;
  end if;

  -- The tick did real work: nothing in this suite calls app.tick, so the
  -- 'scheduler' heartbeat 0004 bootstraps can only have been written by pg_cron.
  select last_ok_at into v_hb from app.heartbeat where name = 'scheduler';
  if v_hb is null or v_hb < clock_timestamp() - interval '10 minutes' then
    raise exception 'TEST 19 FAIL: pg_cron ran but recorded no fresh scheduler heartbeat (%)', v_hb;
  end if;
  raise notice 'TEST 19 PASS: pg_cron ran app.tick (% succeeded run(s) after ~% s), heartbeat at %',
    v_runs, v_waited, v_hb;
end;
$$;

\echo ''
\echo 'ALL TESTS PASSED (05)'
