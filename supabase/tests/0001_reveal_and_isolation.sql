-- ============================================================================
-- 0001_reveal_and_isolation.sql — regression tests for three failures that were
-- each silent, permanent, and invisible to the person harmed by them.
--
--   TEST 1   TECH.md §7.1 rule 4. A reveal must not wait for moderation — but
--            the messages it leaves behind must still arrive. An item approved
--            after its collection revealed used to keep revealed_at = null for
--            ever, and item_select_owner (0002) filters on exactly that, so the
--            recipient never saw it and nobody was told. TECH.md §5.1 calls
--            silent loss the worst failure this product has.
--   TEST 2   TECH.md §6, tenant isolation in the database. Nothing tied
--            collection.recipient_vault_id to the vault owned by
--            recipient_person_id, so a collection could deliver a whole
--            birthday into a third party's vault. Since 0008 §4 the
--            authenticated role cannot INSERT a collection at all (the product
--            only ever used create_collection); the trigger that guards the
--            privileged paths is exercised by tests/05 TEST 17c.
--   TEST 3   PROMPTS.md §2 / FEATURES.md §3.1. Contributors were offered the
--            self-authored sentinels alongside the anchors, and could submit
--            against one — corrupting prompt_id, which §3.1 calls the
--            highest-leverage thing this product will ever learn.
--
-- Assertions raise, they do not print, so psql's ON_ERROR_STOP is the harness.
-- Run with supabase/tests/run.sh (no Docker needed) or, once the stack is up,
-- against `supabase db reset` output with psql.
--
-- These tests read message BODIES they wrote themselves. That is fine: they run
-- against a throwaway cluster seeded with invented fixtures. TECH.md §6's rule
-- is about logs and job payloads, and nothing here writes either.
-- ============================================================================
\set ON_ERROR_STOP on
\pset pager off

-- A third party, for TEST 2: their own account, their own person, their own
-- vault. Everything about them is legitimate except where they point.
insert into auth.users (id, email) values
  ('33333333-3333-3333-3333-333333333333', 'stranger@example.test')
on conflict do nothing;
insert into public.person (id, auth_user_id, display_name, timezone, locale)
values ('aaaaaaaa-0000-0000-0000-00000000a009',
        '33333333-3333-3333-3333-333333333333', 'Stranger', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id)
values ('bbbbbbbb-0000-0000-0000-00000000b009',
        'aaaaaaaa-0000-0000-0000-00000000a009')
on conflict do nothing;

-- ===========================================================================
-- TEST 3a — collection_preview offers the anchors and only the anchors
-- ===========================================================================
set role anon;
select set_config('request.jwt.claim.sub', '', false) \g /dev/null
do $$
declare
  v      jsonb;
  v_cats text[];
begin
  v := public.collection_preview(
         'devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00');
  select array_agg(distinct e ->> 'category')
    into v_cats from jsonb_array_elements(v -> 'prompts') e;
  if v_cats is distinct from array['anchor'] then
    raise exception 'TEST 3a FAIL: preview offered categories %', v_cats;
  end if;
  -- PROMPTS.md §2: five anchors plus "Something else", always last.
  if jsonb_array_length(v -> 'prompts') <> 6 then
    raise exception 'TEST 3a FAIL: expected 6 anchors, got %',
      jsonb_array_length(v -> 'prompts');
  end if;
  if (v -> 'prompts' -> 5 ->> 'id') <> 'anchor.something_else' then
    raise exception 'TEST 3a FAIL: the escape hatch is not last, it is %',
      v -> 'prompts' -> 5 ->> 'id';
  end if;
  raise notice 'TEST 3a PASS: 6 anchors, no sentinels, escape hatch last';
end;
$$;

-- ===========================================================================
-- TEST 3b — a sentinel prompt cannot be submitted against
-- ===========================================================================
do $$
declare v jsonb;
begin
  begin
    v := public.submit_contribution(
           'devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00',
           'self.note', 'a sentinel got through', 'and it should not have',
           'Sneaky');
    raise exception 'TEST 3b FAIL: sentinel accepted, item %', v ->> 'item_id';
  exception when sqlstate '22023' then
    raise notice 'TEST 3b PASS: sentinel rejected (22023)';
  end;
end;
$$;

-- ===========================================================================
-- TEST 3c — an anchor still submits; an unknown id does not
-- ===========================================================================
do $$
declare v jsonb;
begin
  v := public.submit_contribution(
         'devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00',
         'anchor.said', 'You said "you don''t have to decide tonight."',
         'I have used that sentence on about forty other people since.',
         'Meera');
  if v ->> 'item_id' is null then
    raise exception 'TEST 3c FAIL: a valid anchor submission returned no item';
  end if;
  begin
    perform public.submit_contribution(
      'devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00',
      'anchor.nope', 'x', 'y', 'Nobody');
    raise exception 'TEST 3c FAIL: unknown prompt id accepted';
  exception when sqlstate '22023' then
    null;
  end;
  raise notice 'TEST 3c PASS: anchor accepted, unknown prompt rejected';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 2 — a collection may not deliver into a vault its recipient does not
-- own. 0008 §4 closed the whole door: a direct INSERT by an authenticated
-- account is refused before any row-level check runs (42501), for the
-- cross-tenant case AND the honest one. create_collection (0005) is the
-- only way in, and t_collection_recipient_owns_vault still guards it.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub',
                  '33333333-3333-3333-3333-333333333333', false) \g /dev/null
do $$
begin
  begin
    insert into public.collection (
      organizer_person_id, recipient_person_id, recipient_vault_id,
      occasion, reveal_local_date, reveal_local_time, reveal_timezone, surprise)
    values ('aaaaaaaa-0000-0000-0000-00000000a009',
            'aaaaaaaa-0000-0000-0000-00000000a009',
            'bbbbbbbb-0000-0000-0000-00000000b001',   -- someone else's vault
            'birthday', current_date + 30, '09:00', 'Asia/Kolkata', false);
    raise exception 'TEST 2 FAIL: cross-tenant collection was accepted';
  exception when insufficient_privilege then
    raise notice 'TEST 2 PASS: direct INSERT into collection refused (42501)';
  end;
end;
$$;

-- ...and the honest case is refused the same way: there is no authenticated
-- INSERT path to get right, only create_collection.
do $$
begin
  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, reveal_local_date, reveal_local_time, reveal_timezone, surprise)
  values ('aaaaaaaa-0000-0000-0000-00000000a009',
          'aaaaaaaa-0000-0000-0000-00000000a009',
          'bbbbbbbb-0000-0000-0000-00000000b009',
          'birthday', current_date + 30, '09:00', 'Asia/Kolkata', false);
  raise exception 'TEST 2b FAIL: a direct collection INSERT into one''s own vault still works';
exception when insufficient_privilege then
  raise notice 'TEST 2b PASS: even the honest direct INSERT is refused (42501); create_collection is the path';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 1 — the organizer who stops one message short the night before
--
-- The seed collection now holds two contributed items: the seeded one, and the
-- anchor.said one from TEST 3c. Approve exactly one, let the reveal fire, then
-- approve the other the next morning and check the recipient can read both.
-- ===========================================================================
select public.mark_collection_paid('cccccccc-0000-0000-0000-00000000c001',
                                   'razorpay', 'pay_test', 'INR', 49900) \g /dev/null

set role authenticated;
select set_config('request.jwt.claim.sub',
                  '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare
  v_coll  uuid := 'cccccccc-0000-0000-0000-00000000c001';
  v_first uuid;
begin
  select i.id into v_first from public.item i
   where i.collection_id = v_coll order by i.created_at limit 1;
  perform public.moderate_item(v_first, 'approved');
  perform public.schedule_reveal(v_coll);
  raise notice 'TEST 1 setup: 1 of 2 approved, reveal scheduled';
end;
$$;
reset role;

-- The clock fires. Incomplete moderation does not block it (§7.1 rule 4).
do $$
declare v jsonb;
begin
  v := app.execute_reveal('cccccccc-0000-0000-0000-00000000c001');
  if (v ->> 'revealed')::int <> 1 or (v ->> 'outstanding')::int <> 1 then
    raise exception 'TEST 1 FAIL: reveal reported %', v;
  end if;
  raise notice 'TEST 1 setup: the birthday happened — %', v;
end;
$$;

-- The organizer finishes moderating the next morning.
set role authenticated;
select set_config('request.jwt.claim.sub',
                  '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare
  v_coll uuid := 'cccccccc-0000-0000-0000-00000000c001';
  v_late uuid;
begin
  select i.id into v_late from public.item i
   where i.collection_id = v_coll and i.moderation_state = 'pending' limit 1;
  if v_late is null then
    raise exception 'TEST 1 FAIL: nothing was left outstanding to approve';
  end if;
  perform public.moderate_item(v_late, 'approved');
end;
$$;
reset role;

-- The recipient opens their vault. This is the assertion the whole file exists
-- for: before t_item_reveal_late_approval it returned 1, not 2, and no error
-- was ever raised anywhere.
set role authenticated;
select set_config('request.jwt.claim.sub',
                  '11111111-1111-1111-1111-111111111111', false) \g /dev/null
do $$
declare v_n integer;
begin
  select count(*) into v_n from public.item
   where collection_id = 'cccccccc-0000-0000-0000-00000000c001';
  if v_n <> 2 then
    raise exception 'TEST 1 FAIL: the recipient can read % of 2 approved messages', v_n;
  end if;
  raise notice 'TEST 1 PASS: the late approval reached the recipient (% messages)', v_n;
end;
$$;
reset role;

-- ===========================================================================
-- TEST 1b — replay is a no-op: re-approving must not move revealed_at
-- ===========================================================================
create temporary table t1b as
  select i.id, i.revealed_at from public.item i
   where i.collection_id = 'cccccccc-0000-0000-0000-00000000c001'
   order by i.revealed_at desc limit 1;
grant select on t1b to authenticated;

set role authenticated;
select set_config('request.jwt.claim.sub',
                  '22222222-2222-2222-2222-222222222222', false) \g /dev/null
select public.moderate_item((select id from t1b), 'approved') \g /dev/null
reset role;

do $$
declare v_before timestamptz; v_after timestamptz;
begin
  select revealed_at into v_before from t1b;
  select i.revealed_at into v_after from public.item i
   where i.id = (select id from t1b);
  if v_after is distinct from v_before then
    raise exception 'TEST 1b FAIL: revealed_at moved on replay (% -> %)',
      v_before, v_after;
  end if;
  raise notice 'TEST 1b PASS: a replayed approval left revealed_at alone';
end;
$$;

-- ===========================================================================
-- TEST 1c — the invariant itself: nothing approved is left unrevealed
-- ===========================================================================
do $$
declare v_n integer;
begin
  select count(*) into v_n
    from public.item i
    join public.collection c on c.id = i.collection_id
   where c.state = 'revealed'
     and i.moderation_state = 'approved'
     and i.revealed_at is null;
  if v_n <> 0 then
    raise exception 'TEST 1c FAIL: % approved messages are stranded unrevealed', v_n;
  end if;
  raise notice 'TEST 1c PASS: no approved message is stranded';
end;
$$;

-- ===========================================================================
-- TEST 4/5/6 — the same path under a BULK approve.
--
-- The late-reveal trigger is AFTER ROW, so its nested UPDATE runs once the
-- outer statement has finished. If it were BEFORE, or fired per row mid-scan,
-- a multi-row approve would raise "tuple to be updated was already modified by
-- an operation triggered by the current command" — a moderation queue is
-- exactly where a client will send one UPDATE for the whole page.
-- ===========================================================================
do $$
declare
  v_coll   uuid;
  v_secret text;
  i        integer;
begin
  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, reveal_local_date, reveal_local_time, reveal_timezone, state)
  values ('aaaaaaaa-0000-0000-0000-00000000a002',
          'aaaaaaaa-0000-0000-0000-00000000a001',
          'bbbbbbbb-0000-0000-0000-00000000b001',
          'birthday', current_date + 7, '09:00', 'Asia/Kolkata', 'collecting')
  returning id into v_coll;

  v_secret := app.mint_secret();
  insert into public.collection_link (collection_id, token_hash)
  values (v_coll, app.hash_secret(v_secret));

  for i in 1..5 loop
    perform public.submit_contribution(v_secret, 'anchor.moment',
      'thing number ' || i, 'why it mattered ' || i, 'Friend ' || i);
  end loop;

  perform public.mark_collection_paid(v_coll, 'razorpay', 'ref2', 'INR', 49900);
  update public.collection set state = 'scheduled' where id = v_coll;
  perform app.execute_reveal(v_coll);

  perform set_config('av.test_coll', v_coll::text, false);
end;
$$;

do $$
declare v_coll uuid := current_setting('av.test_coll')::uuid; v_n integer;
begin
  select count(*) into v_n from public.item
   where collection_id = v_coll and revealed_at is not null;
  if v_n <> 0 then
    raise exception 'TEST 4 FAIL: % items revealed with nothing approved', v_n;
  end if;
  raise notice 'TEST 4 PASS: a reveal with zero approvals revealed nothing';
end;
$$;

do $$
declare
  v_coll         uuid := current_setting('av.test_coll')::uuid;
  v_n            integer;
  v_clock_before timestamptz;
  v_clock_after  timestamptz;
begin
  select v.change_clock into v_clock_before from public.vault v
   where v.id = 'bbbbbbbb-0000-0000-0000-00000000b001';

  update public.item set moderation_state = 'approved'
   where collection_id = v_coll and moderation_state = 'pending';

  select count(*) into v_n from public.item
   where collection_id = v_coll and revealed_at is null;
  if v_n <> 0 then
    raise exception 'TEST 5 FAIL: % of 5 left unrevealed after a bulk approve', v_n;
  end if;

  select v.change_clock into v_clock_after from public.vault v
   where v.id = 'bbbbbbbb-0000-0000-0000-00000000b001';
  if v_clock_after <= v_clock_before then
    raise exception 'TEST 5 FAIL: change_clock did not advance (% -> %)',
      v_clock_before, v_clock_after;
  end if;
  raise notice 'TEST 5 PASS: a bulk approve revealed all 5 and advanced the clock';
end;
$$;

-- TECH.md §5.2: the reveal must RE-STAMP the row, or a client that was already
-- caught up never learns the message exists.
do $$
declare v_coll uuid := current_setting('av.test_coll')::uuid; v_n integer;
begin
  select count(*) into v_n from public.item i
   where i.collection_id = v_coll and i.updated_at <= i.created_at;
  if v_n <> 0 then
    raise exception 'TEST 6 FAIL: % late-revealed rows carry a stale sync stamp', v_n;
  end if;
  raise notice 'TEST 6 PASS: every late-revealed row re-entered the sync delta';
end;
$$;

-- ===========================================================================
-- TEST 7 — organizer authority ends at the reveal (FEATURES.md §4.6, 0008 §3).
-- Once a message has reached the recipient it is theirs: the organizer can no
-- longer read it (item_select_organizer) and a 'rejected' from them is
-- refused (42501), not turned into a hard delete out of the recipient's vault.
-- Before 0008 this test asserted the opposite — that a post-reveal rejection
-- removed the message and left a tombstone — which was the defect.
-- ===========================================================================
create temporary table t7 as
  select i.id::text as v from public.item i
   where i.collection_id = current_setting('av.test_coll')::uuid limit 1;
grant select on t7 to authenticated;

set role authenticated;
select set_config('request.jwt.claim.sub',
                  '22222222-2222-2222-2222-222222222222', false) \g /dev/null
do $$
declare
  v_coll uuid := current_setting('av.test_coll')::uuid;
  v_id   uuid;
begin
  select i.id into v_id from public.item i where i.collection_id = v_coll limit 1;
  if v_id is not null then
    raise exception 'TEST 7 FAIL: the organizer can still read a revealed item';
  end if;
  begin
    perform public.moderate_item((select t7.v from t7 limit 1)::uuid, 'rejected');
    raise exception 'TEST 7 FAIL: a post-reveal rejection was accepted';
  exception when sqlstate '42501' then
    raise notice 'TEST 7 PASS: revealed items are unreadable to the organizer and a post-reveal rejection is refused (42501)';
  end;
end;
$$;
reset role;

do $$
declare v_n integer; v_state public.moderation_state;
begin
  select count(*) into v_n from public.tombstone t
   where t.reason = 'moderation_rejected';
  if v_n <> 0 then
    raise exception 'TEST 7b FAIL: a refused rejection left % tombstone(s)', v_n;
  end if;
  select i.moderation_state into v_state from public.item i
   where i.id = (select t7.v from t7 limit 1)::uuid;
  if v_state is distinct from 'approved' then
    raise exception 'TEST 7b FAIL: the message is % after the refused rejection', v_state;
  end if;
  raise notice 'TEST 7b PASS: no tombstone; the message is still approved and in the vault';
end;
$$;

-- ===========================================================================
-- TEST 8 — approving BEFORE the reveal must still reveal nothing early. The
-- trigger's guard is c.state = 'revealed'; without it, moderating a collection
-- the week before its birthday would hand the whole thing over on the spot.
-- ===========================================================================
do $$
declare
  v_coll   uuid;
  v_secret text;
  v_n      integer;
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
  perform public.submit_contribution(v_secret, 'anchor.gone_worse',
    'an early approval', 'must not leak', 'Early Bird');

  update public.item set moderation_state = 'approved' where collection_id = v_coll;

  select count(*) into v_n from public.item
   where collection_id = v_coll and revealed_at is not null;
  if v_n <> 0 then
    raise exception 'TEST 8 FAIL: a pre-reveal approval leaked % messages early', v_n;
  end if;
  raise notice 'TEST 8 PASS: approving before the reveal reveals nothing';
end;
$$;

-- ===========================================================================
-- TEST 9 — the collected/anchor invariant holds for a direct insert too
-- (service_role and the seed path), and self-authored items keep their
-- sentinels, which is the whole reason the sentinels exist (FEATURES.md §3.1).
-- ===========================================================================
do $$
begin
  begin
    insert into public.item (vault_id, type, author_person_id, authored_by_owner,
                             provenance, body, collection_id, prompt_id)
    values ('bbbbbbbb-0000-0000-0000-00000000b001', 'appreciation',
            'aaaaaaaa-0000-0000-0000-00000000a003', false, 'collected',
            jsonb_build_object('what_happened', 'x', 'why_it_mattered', 'y'),
            'cccccccc-0000-0000-0000-00000000c001', 'import.screenshot');
    raise exception 'TEST 9 FAIL: a collected item with a sentinel was accepted';
  exception when sqlstate '23514' then
    raise notice 'TEST 9 PASS: collected + sentinel rejected (23514)';
  end;

  insert into public.item (vault_id, type, author_person_id, authored_by_owner,
                           provenance, body, prompt_id)
  values ('bbbbbbbb-0000-0000-0000-00000000b001', 'note',
          'aaaaaaaa-0000-0000-0000-00000000a001', true, 'self',
          jsonb_build_object('what_happened', 'x', 'why_it_mattered', 'y'),
          'self.note');
  raise notice 'TEST 9b PASS: a self-authored item still carries its sentinel';
end;
$$;

\echo ''
\echo 'ALL TESTS PASSED'
