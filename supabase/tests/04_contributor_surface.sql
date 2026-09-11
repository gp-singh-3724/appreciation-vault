-- ============================================================================
-- 04_contributor_surface.sql — regression tests for 0008 §1, §2 and §6: the
-- unauthenticated contributor surface.
--
--   TEST 13  collection_preview succeeds inside a READ ONLY transaction, which
--            is how PostgREST runs a STABLE RPC. Before 0008 every link load
--            raised 25006 and no contribution could enter the system.
--   TEST 14  submit_contribution no longer takes p_author_person_id: the old
--            call shape fails, and the author is always a freshly minted
--            person — never an existing one a caller could name.
--   TEST 15  media_commit promotes pending → uploaded for its one caller, the
--            web server as service_role, in exactly the call shape the web
--            uses (three named arguments, hex hash, no receipt, no auth.uid);
--            refuses the contributor, the vault owner and a stranger; refuses
--            a fact mismatch; and can never resurrect a quarantined object.
--
-- Numbering continues from tests/03 (TEST 12). Assertions raise; ON_ERROR_STOP
-- is the harness. Calls are made AS the role under test; the rows they leave
-- behind are inspected afterwards as postgres, because anon holds no SELECT on
-- any content table (0002 §4) and must keep holding none.
-- ============================================================================
\set ON_ERROR_STOP on
\pset pager off
\pset tuples_only on

-- Fixtures of our own, so this file does not depend on tests/0001 having run.
insert into auth.users (id, email) values
  ('44444444-4444-4444-4444-444444444444', 'stranger04@example.test')
on conflict do nothing;
insert into public.person (id, auth_user_id, display_name, timezone, locale)
values ('aaaaaaaa-0000-0000-0000-00000000a044',
        '44444444-4444-4444-4444-444444444444', 'Stranger04', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id)
values ('bbbbbbbb-0000-0000-0000-00000000b044', 'aaaaaaaa-0000-0000-0000-00000000a044')
on conflict do nothing;

-- Scratch for ids and secrets handed across role switches.
create temporary table t04 (k text primary key, v text);
grant select, insert on t04 to anon, authenticated, service_role;

-- A collection of our own, still collecting. The seed collection is revealed
-- by tests/0001 and tests/02 before this file runs, and a revealed collection's
-- link is (correctly) unavailable, so the seed link cannot carry these tests.
do $$
declare v_coll uuid;
begin
  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, reveal_local_date, reveal_local_time, reveal_timezone, state)
  values ('aaaaaaaa-0000-0000-0000-00000000a002',
          'aaaaaaaa-0000-0000-0000-00000000a001',
          'bbbbbbbb-0000-0000-0000-00000000b001',
          'birthday', current_date + 40, '09:00', 'Asia/Kolkata', 'collecting')
  returning id into v_coll;
  insert into public.collection_link (collection_id, token_hash)
  values (v_coll, app.hash_secret(
    'test04secrettest04secrettest04secrettest04secrettest04secret0000'));
  insert into t04 values ('coll', v_coll::text);
end;
$$;

-- ===========================================================================
-- TEST 13 — the pilot blocker. Exactly PostgREST's shape for a STABLE RPC:
-- a READ ONLY transaction, role anon. The first statement after BEGIN must be
-- SET TRANSACTION, so this test is written at the psql level, not in one DO.
-- ===========================================================================
begin;
set transaction read only;
set local role anon;
select set_config('request.jwt.claim.sub', '', true) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.collection_preview(
         'test04secrettest04secrettest04secrettest04secrettest04secret0000');
  if v ->> 'recipient_name' is distinct from 'Ananya' then
    raise exception 'TEST 13 FAIL: preview returned % in a read-only txn', v;
  end if;
  if v ->> 'collection_id' is distinct from (select t.v from t04 t where t.k = 'coll') then
    raise exception 'TEST 13 FAIL: wrong collection %', v ->> 'collection_id';
  end if;
  raise notice 'TEST 13 PASS: collection_preview succeeds in a READ ONLY transaction';
end;
$$;
commit;
reset role;

-- The lock-free path must not have become a slot-consuming one, and the
-- declaration PostgREST relies on must still be STABLE.
do $$
declare v_count integer; v_vol "char";
begin
  select submission_count into v_count from public.collection_link
   where token_hash = app.hash_secret(
     'test04secrettest04secrettest04secrettest04secrettest04secret0000');
  if v_count <> 0 then
    raise exception 'TEST 13b FAIL: previewing consumed % submission slot(s)', v_count;
  end if;
  select provolatile into v_vol from pg_proc
   where oid = 'public.collection_preview(text)'::regprocedure;
  if v_vol <> 's' then
    raise exception 'TEST 13b FAIL: collection_preview is % not STABLE', v_vol;
  end if;
  raise notice 'TEST 13b PASS: preview is STABLE and consumed no slot';
end;
$$;

-- ...and the submit path still takes the lock and still counts. Under a
-- READ ONLY transaction it must therefore FAIL, which is the proof the split
-- is real and not a lock dropped everywhere.
begin;
set transaction read only;
do $$
begin
  begin
    perform app.resolve_link(
      'test04secrettest04secrettest04secrettest04secrettest04secret0000', true);
    raise exception 'TEST 13c FAIL: the consuming path ran in a read-only txn';
  exception when read_only_sql_transaction then
    raise notice 'TEST 13c PASS: the consuming path still locks (25006 when read-only)';
  end;
end;
$$;
rollback;

-- ===========================================================================
-- TEST 14 — the author can never be chosen by the caller
-- ===========================================================================
set role anon;
select set_config('request.jwt.claim.sub', '', false) \g /dev/null

-- 14a: the old 11-argument shape, positionally and by name, no longer exists.
do $$
declare v jsonb;
begin
  begin
    v := public.submit_contribution(
           'test04secrettest04secrettest04secrettest04secrettest04secret0000',
           'anchor.said', 'planted', 'planted', 'Not Meera',
           null, 'en', null, 'unknown',
           'aaaaaaaa-0000-0000-0000-00000000a003'::uuid,   -- the seed friend
           '[]'::jsonb);
    raise exception 'TEST 14a FAIL: positional p_author_person_id accepted, item %', v ->> 'item_id';
  exception when undefined_function then
    null;
  end;
  begin
    v := public.submit_contribution(
           p_secret => 'test04secrettest04secrettest04secrettest04secrettest04secret0000',
           p_prompt_id => 'anchor.said',
           p_what_happened => 'planted', p_why_it_mattered => 'planted',
           p_author_display_name => 'Not Meera',
           p_author_person_id => 'aaaaaaaa-0000-0000-0000-00000000a003'::uuid);
    raise exception 'TEST 14a FAIL: named p_author_person_id accepted, item %', v ->> 'item_id';
  exception when undefined_function then
    null;
  end;
  raise notice 'TEST 14a PASS: p_author_person_id is gone from the signature (42883)';
end;
$$;

-- 14b: submit under an existing person's exact display name, as anon...
do $$
declare v jsonb;
begin
  insert into t04 values ('t14_t0', clock_timestamp()::text);
  v := public.submit_contribution(
         'test04secrettest04secrettest04secrettest04secrettest04secret0000',
         'anchor.said', 'Same name as the seed friend', 'and still a new person',
         'Meera');
  if v -> 'media' is null or jsonb_typeof(v -> 'media') <> 'array' then
    raise exception 'TEST 14b FAIL: submit did not return a media array: %', v;
  end if;
  insert into t04 values ('t14_item', v ->> 'item_id');
end;
$$;
reset role;

-- ...and the author is a NEW person; the seed friend Meera (a003) is never it.
do $$
declare v_author uuid; v_created timestamptz;
begin
  select i.author_person_id into v_author from public.item i
   where i.id = (select v from t04 where k = 't14_item')::uuid;
  if v_author is null then
    raise exception 'TEST 14b FAIL: item has no author';
  end if;
  if v_author = 'aaaaaaaa-0000-0000-0000-00000000a003' then
    raise exception 'TEST 14b FAIL: the submission was attributed to the existing Meera';
  end if;
  select p.created_at into v_created from public.person p where p.id = v_author;
  if v_created < (select v from t04 where k = 't14_t0')::timestamptz then
    raise exception 'TEST 14b FAIL: author % pre-dates the submission', v_author;
  end if;
  raise notice 'TEST 14b PASS: author is a freshly minted person (%)', v_author;
end;
$$;

-- 14c: exactly one submit_contribution exists and no parameter of it is a uuid.
do $$
declare v_n integer; v_args text;
begin
  select count(*), min(pg_get_function_identity_arguments(oid)) into v_n, v_args
    from pg_proc where proname = 'submit_contribution'
     and pronamespace = 'public'::regnamespace;
  if v_n <> 1 then
    raise exception 'TEST 14c FAIL: % overloads of submit_contribution', v_n;
  end if;
  if v_args ~* 'uuid' or v_args ~* 'author_person' then
    raise exception 'TEST 14c FAIL: signature still carries a person id: %', v_args;
  end if;
  raise notice 'TEST 14c PASS: one submit_contribution, no person-id parameter';
end;
$$;

-- ===========================================================================
-- TEST 15 — media_commit, in the shape its ONE caller uses.
--
-- web/src/lib/server/media/commit.ts calls it as service_role, by parameter
-- name, with exactly three arguments and the hash in Postgres' own hex form
-- (`\x…`), after it has computed that hash from the bytes in R2. The first
-- cut of 0008 §6 refused that call unconditionally (it wanted a receipt or
-- auth.uid()), and because the web deliberately never throws from the commit,
-- every contributed photo stayed 'pending' — invisible in the reveal — with a
-- log line as the only trace. 15c is that call, verbatim in shape; 15d is a
-- service_role session that does NOT carry PostgREST's claims.
--
-- Everyone who could have asserted a hash is refused: the contributor (anon,
-- even holding the receipt), the vault owner, a stranger. Two contributions
-- with one attachment each, A and B. Bodies here are invented fixtures.
-- ===========================================================================
set role anon;
select set_config('request.jwt.claim.sub', '', false) \g /dev/null
do $$
declare va jsonb; vb jsonb;
begin
  va := public.submit_contribution(
          'test04secrettest04secrettest04secrettest04secrettest04secret0000',
          'anchor.moment', 'with a photo', 'of the day', 'Photo A', null, 'en', null, 'unknown',
          '[{"r2_key":"t15/a.jpg","mime":"image/jpeg","byte_size":1234}]'::jsonb);
  vb := public.submit_contribution(
          'test04secrettest04secrettest04secrettest04secrettest04secret0000',
          'anchor.moment', 'with another photo', 'of the day', 'Photo B', null, 'en', null, 'unknown',
          '[{"r2_key":"t15/b.jpg","mime":"image/jpeg","byte_size":5678}]'::jsonb);
  insert into t04 values
    ('media_a',   va -> 'media' -> 0 ->> 'media_id'),
    ('receipt_a', va ->> 'receipt_secret'),
    ('item_a',    va ->> 'item_id'),
    ('media_b',   vb -> 'media' -> 0 ->> 'media_id'),
    ('receipt_b', vb ->> 'receipt_secret');
  if (select v from t04 where k = 'media_a') is null then
    raise exception 'TEST 15 setup FAIL: submit returned no media id: %', va;
  end if;
end;
$$;

-- 15a: the contributor cannot commit their own upload — not with the receipt
-- secret they were just handed, not without it. Whatever the browser knows
-- is not a credential for asserting a hash.
do $$
declare
  v_media uuid := (select v from t04 where k = 'media_a')::uuid;
  v_hash  bytea := sha256('a'::bytea);
begin
  begin
    perform public.media_commit(v_media, v_hash, 1234);
    raise exception 'TEST 15a FAIL: anon committed its own upload';
  exception when sqlstate '42501' then null; end;
  begin
    -- The old receipt-bearing shape must be gone entirely, not merely refused.
    perform public.media_commit(v_media, v_hash, 1234, (select v from t04 where k = 'receipt_a'));
    raise exception 'TEST 15a FAIL: a receipt-bearing media_commit still exists';
  exception when sqlstate '42883' then null; end;
end;
$$;
reset role;

-- 15b: the vault owner (authenticated, the recipient) and a stranger who owns
-- another vault are both refused. The owner has every right to the photo
-- once it is theirs; none to declare what its bytes hash to.
set role authenticated;
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false) \g /dev/null
do $$
declare v_media uuid := (select v from t04 where k = 'media_b')::uuid;
begin
  begin
    perform public.media_commit(v_media, sha256('b'::bytea), 5678);
    raise exception 'TEST 15b FAIL: the vault owner committed media B';
  exception when sqlstate '42501' then null; end;
end;
$$;
select set_config('request.jwt.claim.sub', '44444444-4444-4444-4444-444444444444', false) \g /dev/null
do $$
declare v_media uuid := (select v from t04 where k = 'media_b')::uuid;
begin
  begin
    perform public.media_commit(v_media, sha256('b'::bytea), 5678);
    raise exception 'TEST 15b FAIL: a stranger committed the recipient''s media';
  exception when sqlstate '42501' then null; end;
end;
$$;
reset role;

-- None of the refusals above may have touched either row.
do $$
declare v_n integer;
begin
  select count(*) into v_n from public.media_object
   where id in ((select v from t04 where k = 'media_a')::uuid,
                (select v from t04 where k = 'media_b')::uuid)
     and state = 'pending' and content_hash is null;
  if v_n <> 2 then
    raise exception 'TEST 15a/b FAIL: a refused commit changed a row (% of 2 still pending)', v_n;
  end if;
  raise notice 'TEST 15a PASS: anon refused (42501) with or without the receipt; old 4-arg shape gone (42883)';
  raise notice 'TEST 15b PASS: vault owner and stranger refused (42501); both rows untouched';
end;
$$;

-- 15c: THE WEB'S CALL, in exactly its shape. PostgREST runs a service_role
-- request as `SET LOCAL ROLE service_role` with request.jwt.claims carrying
-- {"role":"service_role"} and auth.uid() = null; a POST /rpc/media_commit
-- body of {p_media_id, p_content_hash: "\x<hex>", p_byte_size} becomes a
-- named-argument call with those three parameters and nothing else.
-- First commit → uploaded; a replay with the same facts is a no-op; a replay
-- with a different hash is refused (AV002); a wrong byte_size (AV002) and a
-- malformed hash (22023) are refused; an unknown id is P0002.
begin;
set local role service_role;
select set_config('request.jwt.claims', '{"role":"service_role","iss":"supabase"}', true) \g /dev/null
select set_config('request.jwt.claim.sub', '', true) \g /dev/null
do $$
declare
  v_media uuid := (select v from t04 where k = 'media_a')::uuid;
  v_hex   text := '\x' || encode(sha256('a'::bytea), 'hex');
  v       jsonb;
begin
  if auth.uid() is not null then
    raise exception 'TEST 15c setup FAIL: a service_role session has auth.uid() = %', auth.uid();
  end if;

  v := public.media_commit(p_media_id     := v_media,
                           p_content_hash := v_hex::bytea,
                           p_byte_size    := 1234);
  if (v ->> 'state') <> 'uploaded' or (v ->> 'replayed')::boolean then
    raise exception 'TEST 15c FAIL: first commit reported %', v;
  end if;

  v := public.media_commit(p_media_id     := v_media,
                           p_content_hash := v_hex::bytea,
                           p_byte_size    := 1234);
  if (v ->> 'replayed')::boolean is not true then
    raise exception 'TEST 15c FAIL: replay was not reported as such: %', v;
  end if;

  begin
    perform public.media_commit(p_media_id     := v_media,
                                p_content_hash := sha256('b'::bytea),
                                p_byte_size    := 1234);
    raise exception 'TEST 15c FAIL: a different hash overwrote an uploaded object';
  exception when sqlstate 'AV002' then null; end;
  begin
    perform public.media_commit(p_media_id     := v_media,
                                p_content_hash := v_hex::bytea,
                                p_byte_size    := 9999);
    raise exception 'TEST 15c FAIL: byte_size mismatch accepted';
  exception when sqlstate 'AV002' then null; end;
  begin
    perform public.media_commit(p_media_id     := v_media,
                                p_content_hash := '\x00'::bytea,
                                p_byte_size    := 1234);
    raise exception 'TEST 15c FAIL: a 1-byte hash accepted';
  exception when sqlstate '22023' then null; end;
  begin
    perform public.media_commit(p_media_id     := gen_random_uuid(),
                                p_content_hash := v_hex::bytea,
                                p_byte_size    := 1234);
    raise exception 'TEST 15c FAIL: an unknown media id did not raise';
  exception when sqlstate 'P0002' then null; end;
end;
$$;
commit;
do $$
declare v_row public.media_object%rowtype;
begin
  select * into v_row from public.media_object
   where id = (select v from t04 where k = 'media_a')::uuid;
  if v_row.state <> 'uploaded' or v_row.content_hash <> sha256('a'::bytea)
     or v_row.byte_size <> 1234 then
    raise exception 'TEST 15c FAIL: after commit row is % / % / %',
      v_row.state, v_row.byte_size, v_row.content_hash;
  end if;
  raise notice 'TEST 15c PASS: service_role, three named args, hex hash, no receipt → uploaded; replay no-op; AV002/22023/P0002 refusals';
end;
$$;

-- 15d: a wrong byte_size on a still-pending row is refused too — the row is
-- the record of what submit_contribution agreed to — and a service_role
-- session WITHOUT PostgREST's claims (a worker, a psql operator) still
-- commits: the role is the credential, not the JWT.
set role service_role;
do $$
declare v_media uuid := (select v from t04 where k = 'media_b')::uuid; v jsonb;
begin
  begin
    perform public.media_commit(v_media, sha256('b'::bytea), 5679);
    raise exception 'TEST 15d FAIL: byte_size mismatch on a pending row accepted';
  exception when sqlstate 'AV002' then null; end;
  if (select state from public.media_object where id = v_media) <> 'pending' then
    raise exception 'TEST 15d FAIL: a refused commit promoted media B';
  end if;
  v := public.media_commit(v_media, sha256('b'::bytea), 5678);
  if (select state from public.media_object where id = v_media) <> 'uploaded' then
    raise exception 'TEST 15d FAIL: service_role commit did not promote: %', v;
  end if;
  raise notice 'TEST 15d PASS: pending-row size mismatch AV002; service_role without JWT claims commits';
end;
$$;
reset role;

-- 15e: a quarantined object (its item was removed) can never come back —
-- not even for the server.
do $$
declare v_media uuid := (select v from t04 where k = 'media_a')::uuid;
begin
  perform app.remove_item((select v from t04 where k = 'item_a')::uuid, 'owner_deleted');
  if (select state from public.media_object where id = v_media) <> 'quarantined' then
    raise exception 'TEST 15e setup FAIL: removal did not quarantine the media';
  end if;
end;
$$;
set role service_role;
do $$
declare v_media uuid := (select v from t04 where k = 'media_a')::uuid;
begin
  begin
    perform public.media_commit(v_media, sha256('a'::bytea), 1234);
    raise exception 'TEST 15e FAIL: a quarantined object was re-committed';
  exception when sqlstate '42501' then null; end;
  if (select state from public.media_object where id = v_media) <> 'quarantined' then
    raise exception 'TEST 15e FAIL: state left quarantined';
  end if;
  raise notice 'TEST 15e PASS: a quarantined object stays quarantined';
end;
$$;
reset role;

-- 15f: the ACL and the signature. Exactly one media_commit, with exactly the
-- three parameter names the web sends (a renamed parameter would 404 as
-- PGRST202 in production and the photo would stay pending); service_role may
-- execute it and anon/authenticated may not; SECURITY DEFINER with an empty
-- search_path like every other definer function here.
do $$
declare p oid; v_cfg text[]; v_n integer; v_args text;
begin
  select count(*) into v_n from pg_proc
   where pronamespace = 'public'::regnamespace and proname = 'media_commit';
  if v_n <> 1 then
    raise exception 'TEST 15f FAIL: % overloads of media_commit', v_n;
  end if;
  select oid, proconfig, pg_get_function_identity_arguments(oid)
    into p, v_cfg, v_args
    from pg_proc
   where pronamespace = 'public'::regnamespace and proname = 'media_commit';
  if v_args <> 'p_media_id uuid, p_content_hash bytea, p_byte_size bigint' then
    raise exception 'TEST 15f FAIL: signature is not the web''s: %', v_args;
  end if;
  if has_function_privilege('anon', p, 'EXECUTE') then
    raise exception 'TEST 15f FAIL: anon can execute media_commit';
  end if;
  if has_function_privilege('authenticated', p, 'EXECUTE') then
    raise exception 'TEST 15f FAIL: authenticated can execute media_commit';
  end if;
  if not has_function_privilege('service_role', p, 'EXECUTE') then
    raise exception 'TEST 15f FAIL: service_role cannot execute media_commit — the web''s path is dead';
  end if;
  if not (select prosecdef from pg_proc where oid = p) then
    raise exception 'TEST 15f FAIL: media_commit is not SECURITY DEFINER';
  end if;
  -- pg_proc.proconfig renders `set search_path = ''` as search_path=""
  if not exists (select 1 from unnest(v_cfg) c where c in ('search_path=', 'search_path=""')) then
    raise exception 'TEST 15f FAIL: media_commit does not pin search_path: %', v_cfg;
  end if;
  raise notice 'TEST 15f PASS: one media_commit(p_media_id, p_content_hash, p_byte_size), service_role only, definer, search_path pinned';
end;
$$;

\echo ''
\echo 'ALL TESTS PASSED (04)'
