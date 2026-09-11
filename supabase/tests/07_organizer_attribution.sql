-- ============================================================================
-- 07_organizer_attribution.sql — regression tests for 0011: the organizer sees
-- who wrote each message they are being asked to judge and nothing else (§1),
-- and the Stage 1→2 gate can actually be counted (§2).
--
--   TEST 26  app.person_visible()'s fourth branch.
--            26a the organizer reads the display_name of every contributor to
--                their own collection — the embed the moderation queue does;
--            26b no organizer can see another organizer's contributors;
--            26c person is still not a directory: the organizer's visible set
--                is exactly self + recipient + their own contributors, and the
--                seed's unrelated people stay invisible;
--            26d anon reads no person row at all;
--            26e the name ends where the body ends (0008 §3): once an item has
--                revealed, its author is no longer visible to the organizer,
--                while a message still pending after the birthday keeps both;
--            26f one contributor writing twice is TWO person rows — which is
--                why the organizer surfaces de-duplicate by NAME, and why
--                0008 §2's "always a new person" is not being undone here.
--
--   TEST 27  public.adoption_counts() — the Stage 1→2 gate counted in SQL,
--            with its own header block below.
--
-- Numbering continues from tests/06 (TEST 25). The late-approval half of this
-- work (an organizer approving after the reveal, and the item being delivered)
-- is already covered by TEST 16d in tests/05 and is not repeated here.
--
-- Bodies are invented fixtures. Sessions switch with SET ROLE plus
-- request.jwt.claim.sub, as tests/05 and tests/06 do.
-- ============================================================================
\set ON_ERROR_STOP on
\pset pager off
\pset tuples_only on

-- Two organizers who have never heard of each other, and a bystander account.
insert into auth.users (id, email) values
  ('a7a7a7a7-0000-0000-0000-0000000000a7', 'organizer07a@example.test'),
  ('b7b7b7b7-0000-0000-0000-0000000000b7', 'organizer07b@example.test')
on conflict do nothing;

insert into public.person (id, auth_user_id, display_name, timezone, locale) values
  ('aaaaaaaa-0000-0000-0000-00000000a07a',
   'a7a7a7a7-0000-0000-0000-0000000000a7', 'Organizer07A', 'Europe/London', 'en'),
  ('aaaaaaaa-0000-0000-0000-00000000a07b',
   'b7b7b7b7-0000-0000-0000-0000000000b7', 'Organizer07B', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id) values
  ('bbbbbbbb-0000-0000-0000-00000000b07a', 'aaaaaaaa-0000-0000-0000-00000000a07a'),
  ('bbbbbbbb-0000-0000-0000-00000000b07b', 'aaaaaaaa-0000-0000-0000-00000000a07b')
on conflict do nothing;

create temporary table t07 (k text primary key, v text);
grant select, insert, update on t07 to authenticated;

-- ===========================================================================
-- Setup. Organizer A collects for a grandmother in Chennai who has never
-- signed in (create_collection, 0005); three messages arrive, two of them from
-- the same aunt — the same display name, submitted twice. Organizer B runs an
-- unrelated collection of their own with one contributor.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', 'a7a7a7a7-0000-0000-0000-0000000000a7', false) \g /dev/null
do $$
declare v_coll uuid; v_secret text;
begin
  v_coll := public.create_collection('Recipient07A', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 5, '09:00', null, true);
  select l.secret into v_secret from public.create_collection_link(v_coll, null, 200) l;
  insert into t07 values ('collA', v_coll::text), ('secretA', v_secret);
end;
$$;
reset role;

set role authenticated;
select set_config('request.jwt.claim.sub', 'b7b7b7b7-0000-0000-0000-0000000000b7', false) \g /dev/null
do $$
declare v_coll uuid; v_secret text;
begin
  v_coll := public.create_collection('Recipient07B', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 5, '09:00', null, true);
  select l.secret into v_secret from public.create_collection_link(v_coll, null, 200) l;
  insert into t07 values ('collB', v_coll::text), ('secretB', v_secret);
end;
$$;
reset role;

do $$
declare
  v1 jsonb; v2 jsonb; v3 jsonb; v4 jsonb;
  v_collA uuid := (select t07.v from t07 where k = 'collA')::uuid;
  v_c     public.collection%rowtype;
begin
  select * into v_c from public.collection where id = v_collA;
  insert into t07 values ('rpersonA', v_c.recipient_person_id::text),
                         ('rvaultA',  v_c.recipient_vault_id::text);

  -- The same aunt, twice. 0008 §2 mints a fresh person row each time on purpose.
  v1 := public.submit_contribution((select t07.v from t07 where k = 'secretA'),
          'anchor.showed_up', 'she sat with me in the hospital corridor', 'a', 'Priya');
  v2 := public.submit_contribution((select t07.v from t07 where k = 'secretA'),
          'anchor.good_at', 'and she remembered every name at the wedding', 'b', 'Priya');
  v3 := public.submit_contribution((select t07.v from t07 where k = 'secretA'),
          'anchor.moment', 'he drove four hours without being asked', 'c', 'Arjun');
  v4 := public.submit_contribution((select t07.v from t07 where k = 'secretB'),
          'anchor.showed_up', 'a message in a different collection entirely', 'd', 'Rohit');
  insert into t07 values ('i1', v1 ->> 'item_id'), ('i2', v2 ->> 'item_id'),
                         ('i3', v3 ->> 'item_id'), ('i4', v4 ->> 'item_id');
end;
$$;

-- ===========================================================================
-- TEST 26a — the organizer reads the contributor's name
--
-- The exact shape the moderation queue uses: every item of the collection,
-- joined to its author's person row under the caller's own RLS. Before 0011
-- every one of these joins resolved to null and the v1 safety check was
-- performed blind.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', 'a7a7a7a7-0000-0000-0000-0000000000a7', false) \g /dev/null
do $$
declare
  v_collA uuid := (select t07.v from t07 where k = 'collA')::uuid;
  v_named integer; v_null integer; v_names text;
begin
  select count(*) filter (where p.id is not null),
         count(*) filter (where p.id is null),
         string_agg(p.display_name, ',' order by i.created_at, i.id)
    into v_named, v_null, v_names
    from public.item i
    left join public.person p on p.id = i.author_person_id
   where i.collection_id = v_collA;

  if v_named <> 3 or v_null <> 0 then
    raise exception 'TEST 26a FAIL: % of 3 authors resolved, % still null', v_named, v_null;
  end if;
  if v_names <> 'Priya,Priya,Arjun' then
    raise exception 'TEST 26a FAIL: the organizer read the names as %', v_names;
  end if;
  raise notice 'TEST 26a PASS: the organizer reads every contributor name on their own collection';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 26b — and only on their own
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', 'a7a7a7a7-0000-0000-0000-0000000000a7', false) \g /dev/null
do $$
declare v_n integer;
begin
  -- Asked by name rather than by id on purpose: if the branch leaked, a name
  -- query is how an organizer would find out, and it must come back empty.
  select count(*) into v_n from public.person p
   where p.display_name = 'Rohit';
  if v_n <> 0 then
    raise exception 'TEST 26b FAIL: organizer A can see % person row(s) of organizer B''s contributor', v_n;
  end if;
  select count(*) into v_n from public.person p
   where p.id = 'aaaaaaaa-0000-0000-0000-00000000a07b';
  if v_n <> 0 then
    raise exception 'TEST 26b FAIL: organizer A can see organizer B''s own person row';
  end if;
  raise notice 'TEST 26b PASS: another organizer''s contributors and account are invisible';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 26c — person is still not a directory
--
-- The caller's whole visible set is enumerated: themselves, the recipient of
-- their own collection, and the three people who wrote into it. Nothing from
-- the seed, nothing from the other collection, nothing else in the table.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', 'a7a7a7a7-0000-0000-0000-0000000000a7', false) \g /dev/null
do $$
declare v_visible integer; v_unexpected text;
begin
  select count(*) into v_visible from public.person;

  select string_agg(p.display_name, ',' order by p.display_name) into v_unexpected
    from public.person p
   where p.id not in (
     'aaaaaaaa-0000-0000-0000-00000000a07a',
     (select t07.v from t07 where k = 'rpersonA')::uuid)
     and p.display_name not in ('Priya', 'Arjun');

  if v_visible <> 5 or v_unexpected is not null then
    raise exception 'TEST 26c FAIL: % person rows visible, unexpected: %', v_visible, v_unexpected;
  end if;
  raise notice 'TEST 26c PASS: exactly self + recipient + own contributors are visible, nothing else';
end;
$$;
reset role;

do $$
declare v_total integer;
begin
  select count(*) into v_total from public.person;
  if v_total <= 5 then
    raise exception 'TEST 26c FAIL: the table holds only % rows, so 26c proved nothing', v_total;
  end if;
  raise notice 'TEST 26c PASS: the table itself holds % rows, so the visible 5 is a real restriction', v_total;
end;
$$;

-- ===========================================================================
-- TEST 26d — anon reads no person row
--
-- The contributor web app is unauthenticated and must learn nothing about
-- anybody from this table; 0011 adds no anon path.
-- ===========================================================================
set role anon;
do $$
declare v_n integer;
begin
  begin
    select count(*) into v_n from public.person;
  exception when insufficient_privilege then
    raise notice 'TEST 26d PASS: anon has no select privilege on public.person at all';
    return;
  end;
  if v_n <> 0 then
    raise exception 'TEST 26d FAIL: anon read % person row(s)', v_n;
  end if;
  raise notice 'TEST 26d PASS: anon reads no person row';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 26e — the name ends where the body ends (0008 §3)
--
-- The clock reveals. Priya's first message was approved and is now the
-- recipient's; Arjun's is still pending, which TECH.md §7.1 rule 4 says the
-- organizer may still approve. So Arjun stays visible and the author of the
-- revealed item does not — the same line item_select_organizer draws.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', 'a7a7a7a7-0000-0000-0000-0000000000a7', false) \g /dev/null
do $$
begin
  perform public.moderate_item((select t07.v from t07 where k = 'i1')::uuid, 'approved');
end;
$$;
reset role;

do $$
declare v_collA uuid := (select t07.v from t07 where k = 'collA')::uuid; v jsonb; v_author uuid;
begin
  update public.collection set state = 'scheduled' where id = v_collA;
  v := app.execute_reveal(v_collA);
  if (v ->> 'revealed')::int <> 1 or (v ->> 'outstanding')::int <> 2 then
    raise exception 'TEST 26e setup FAIL: reveal reported %', v;
  end if;
  select author_person_id into v_author from public.item
   where id = (select t07.v from t07 where k = 'i1')::uuid;
  insert into t07 values ('revealed_author', v_author::text);
end;
$$;

set role authenticated;
select set_config('request.jwt.claim.sub', 'a7a7a7a7-0000-0000-0000-0000000000a7', false) \g /dev/null
do $$
declare
  v_revealed_author uuid := (select t07.v from t07 where k = 'revealed_author')::uuid;
  v_n integer; v_names text;
begin
  select count(*) into v_n from public.person where id = v_revealed_author;
  if v_n <> 0 then
    raise exception 'TEST 26e FAIL: the author of a revealed message is still visible';
  end if;

  -- The still-pending messages keep their names, because they keep their bodies.
  select string_agg(p.display_name, ',' order by p.display_name) into v_names
    from public.item i
    join public.person p on p.id = i.author_person_id
   where i.collection_id = (select t07.v from t07 where k = 'collA')::uuid;
  if v_names is distinct from 'Arjun,Priya' then
    raise exception 'TEST 26e FAIL: the organizer reads the remaining names as %', v_names;
  end if;
  raise notice 'TEST 26e PASS: a revealed author is invisible; names survive on what is still pending';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 26f — the same aunt twice is two person rows
--
-- 0008 §2 mints a fresh person on every submission and that is deliberate: an
-- unauthenticated caller may name themselves and may never claim to BE an
-- existing person. The consequence is that attribution cannot be de-duplicated
-- by person id, so the organizer's surfaces de-duplicate by NAME — without
-- which one aunt writing twice reads "Priya, Priya and Arjun".
-- ===========================================================================
do $$
declare v_rows integer; v_distinct integer;
begin
  select count(*), count(distinct i.author_person_id) into v_rows, v_distinct
    from public.item i
    join public.person p on p.id = i.author_person_id
   where i.collection_id = (select t07.v from t07 where k = 'collA')::uuid
     and p.display_name = 'Priya';
  if v_rows <> 2 or v_distinct <> 2 then
    raise exception 'TEST 26f FAIL: two submissions from one name gave % items over % person rows',
      v_rows, v_distinct;
  end if;
  raise notice 'TEST 26f PASS: one name submitting twice is two person rows (0008 §2), so names de-duplicate by name';
end;
$$;

-- ===========================================================================
-- TEST 27 — 0011 §2: public.adoption_counts(), the Stage 1→2 gate counted in
-- SQL.
--
-- The gate is "contributors open their own empty vault at a measurable rate".
-- What makes it measurable with no new column and no analytics is that a
-- vault's ORIGIN is already written down in who owns it: create_collection
-- (0005) mints a recipient person with no auth_user_id, provisionVault inserts
-- one carrying the account's. The failure this test exists to prevent is a
-- number that quietly flatters the product — an organizer's own vault, or a
-- gift vault nobody has claimed, counted as somebody who started one for
-- themselves.
--
--   27a the five origins are told apart, and p_since is a real window;
--   27b a vault opened and never used is counted as empty;
--   27c a claim moves a gift vault across, and STAYS across after the
--       claimant's auth user is erased — because the count follows the same
--       memory the claim's own AV003 rule follows (recovery_event), not the
--       binding that `on delete set null` wipes;
--   27d operator-only: neither anon nor authenticated may execute it.
-- ===========================================================================

-- Everything below is created after this instant, so the window excludes the
-- seed and every fixture of tests/01-06 and of TEST 26 above.
insert into t07 values ('t0', clock_timestamp()::text);

insert into auth.users (id, email) values
  ('c7c7c7c7-0000-0000-0000-0000000000c7', 'own07@example.test'),
  ('d7d7d7d7-0000-0000-0000-0000000000d7', 'organizer07c@example.test'),
  ('e7e7e7e7-0000-0000-0000-0000000000e7', 'claimant07@example.test')
on conflict do nothing;

-- C: an account with a vault and no collection at all. THE NUMERATOR.
insert into public.person (id, auth_user_id, display_name, timezone, locale) values
  ('aaaaaaaa-0000-0000-0000-00000000a07c',
   'c7c7c7c7-0000-0000-0000-0000000000c7', 'Own07', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id) values
  ('bbbbbbbb-0000-0000-0000-00000000b07c', 'aaaaaaaa-0000-0000-0000-00000000a07c')
on conflict do nothing;

-- D: an account that came through the organizer door instead.
insert into public.person (id, auth_user_id, display_name, timezone, locale) values
  ('aaaaaaaa-0000-0000-0000-00000000a07d',
   'd7d7d7d7-0000-0000-0000-0000000000d7', 'Organizer07C', 'Europe/London', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id) values
  ('bbbbbbbb-0000-0000-0000-00000000b07d', 'aaaaaaaa-0000-0000-0000-00000000a07d')
on conflict do nothing;

-- E: a vault whose owner has no account and is party to no collection — the
-- emptied person row app.adopt_person releases (RUNBOOK.md §6.4).
insert into public.person (id, display_name, timezone, locale) values
  ('aaaaaaaa-0000-0000-0000-00000000a07e', 'Detached07', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id) values
  ('bbbbbbbb-0000-0000-0000-00000000b07e', 'aaaaaaaa-0000-0000-0000-00000000a07e')
on conflict do nothing;

-- D collects for somebody who has never signed in: one more person, one more
-- vault, and one contribution written into it.
set role authenticated;
select set_config('request.jwt.claim.sub', 'd7d7d7d7-0000-0000-0000-0000000000d7', false) \g /dev/null
do $$
declare v_coll uuid; v_secret text; v_c public.collection%rowtype;
begin
  v_coll := public.create_collection('Recipient07C', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 9, '09:00', null, true);
  select l.secret into v_secret from public.create_collection_link(v_coll, null, 200) l;
  select * into v_c from public.collection where id = v_coll;
  insert into t07 values ('collC',    v_coll::text),
                         ('secretC',  v_secret),
                         ('rpersonC', v_c.recipient_person_id::text),
                         ('rvaultC',  v_c.recipient_vault_id::text);
  perform public.submit_contribution(v_secret, 'anchor.showed_up',
                                     'one message into C''s collection', 'z', 'Friend Z');
end;
$$;
reset role;

-- ---------------------------------------------------------------------------
-- TEST 27a — five origins, told apart, inside a window
-- ---------------------------------------------------------------------------
do $$
declare v jsonb; v_all jsonb; v_since timestamptz := (select t07.v from t07 where k = 't0')::timestamptz;
begin
  v := public.adoption_counts(v_since);
  if (v ->> 'vaults')::int <> 4 then
    raise exception 'TEST 27a FAIL: expected 4 vaults in the window, got %', v;
  end if;
  if (v ->> 'own')::int <> 1 then
    raise exception 'TEST 27a FAIL: own should be 1 (only C started one of their own): %', v;
  end if;
  if (v ->> 'organizer')::int <> 1 then
    raise exception 'TEST 27a FAIL: D''s own vault must count as organizer, not as own: %', v;
  end if;
  if (v ->> 'gift_unclaimed')::int <> 1 or (v ->> 'gift_claimed')::int <> 0 then
    raise exception 'TEST 27a FAIL: the collection-minted recipient is unclaimed: %', v;
  end if;
  if (v ->> 'detached')::int <> 1 then
    raise exception 'TEST 27a FAIL: the account-less, collection-less vault must be detached: %', v;
  end if;
  if (v ->> 'contributions')::int <> 1 then
    raise exception 'TEST 27a FAIL: one contribution was written in the window: %', v;
  end if;
  -- The window is real: without it the seed and tests/01-06 are included.
  v_all := public.adoption_counts();
  if (v_all ->> 'vaults')::int <= (v ->> 'vaults')::int
     or (v_all ->> 'contributions')::int <= (v ->> 'contributions')::int then
    raise exception 'TEST 27a FAIL: p_since did not narrow anything — all=%, window=%', v_all, v;
  end if;
  raise notice 'TEST 27a PASS: own 1, organizer 1, gift_unclaimed 1, detached 1, contributions 1 in the window';
end;
$$;

-- ---------------------------------------------------------------------------
-- TEST 27b — a vault opened and never used is not adoption
-- ---------------------------------------------------------------------------
do $$
declare v jsonb; v_since timestamptz := (select t07.v from t07 where k = 't0')::timestamptz;
begin
  v := public.adoption_counts(v_since);
  if (v ->> 'own_still_empty')::int <> 1 then
    raise exception 'TEST 27b FAIL: C''s vault is empty and should be counted so: %', v;
  end if;

  insert into public.item (vault_id, type, author_person_id, authored_by_owner,
                           provenance, body, prompt_id)
  values ('bbbbbbbb-0000-0000-0000-00000000b07c', 'note',
          'aaaaaaaa-0000-0000-0000-00000000a07c', true, 'self',
          jsonb_build_object('what_happened', 'something I kept', 'why_it_mattered', 'mine'),
          'self.note');

  v := public.adoption_counts(v_since);
  if (v ->> 'own')::int <> 1 or (v ->> 'own_still_empty')::int <> 0 then
    raise exception 'TEST 27b FAIL: after the first item, own=1 and own_still_empty=0: %', v;
  end if;
  -- An item of one's own is not a contribution: the denominator is unmoved.
  if (v ->> 'contributions')::int <> 1 then
    raise exception 'TEST 27b FAIL: a self-authored item became a contribution: %', v;
  end if;
  raise notice 'TEST 27b PASS: own_still_empty 1 -> 0 on the first item, and own items are not contributions';
end;
$$;

-- ---------------------------------------------------------------------------
-- TEST 27c — a claim moves a gift vault across, and an erased auth user does
-- not move it back
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claim.sub', 'd7d7d7d7-0000-0000-0000-0000000000d7', false) \g /dev/null
do $$
declare v_secret text;
begin
  select l.secret into v_secret
    from public.create_recipient_link((select t07.v from t07 where k = 'collC')::uuid) l;
  if v_secret is null then
    raise exception 'TEST 27c setup FAIL: create_recipient_link returned no secret';
  end if;
  insert into t07 values ('rlinkC', v_secret);
end;
$$;
reset role;

set role authenticated;
select set_config('request.jwt.claim.sub', 'e7e7e7e7-0000-0000-0000-0000000000e7', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.claim_vault((select t07.v from t07 where k = 'rlinkC'));
  if not (v ->> 'ok')::boolean then
    raise exception 'TEST 27c setup FAIL: claim returned %', v;
  end if;
end;
$$;
reset role;

do $$
declare v jsonb; v_since timestamptz := (select t07.v from t07 where k = 't0')::timestamptz;
begin
  v := public.adoption_counts(v_since);
  if (v ->> 'gift_claimed')::int <> 1 or (v ->> 'gift_unclaimed')::int <> 0 then
    raise exception 'TEST 27c FAIL: the claim did not move the gift vault: %', v;
  end if;
  if (v ->> 'own')::int <> 1 then
    raise exception 'TEST 27c FAIL: a claimed gift vault must never be counted as own: %', v;
  end if;

  -- The erasure 0001's `references auth.users on delete set null` produces.
  -- claim_vault refuses on "ever adopted" rather than on the binding (0010 §6,
  -- AV003); the count has to agree with that rule or it under-reports claims.
  update public.person set auth_user_id = null
   where id = (select t07.v from t07 where k = 'rpersonC')::uuid;
  v := public.adoption_counts(v_since);
  if (v ->> 'gift_claimed')::int <> 1 or (v ->> 'gift_unclaimed')::int <> 0 then
    raise exception 'TEST 27c FAIL: erasing the auth user made a claimed vault look unclaimed: %', v;
  end if;
  raise notice 'TEST 27c PASS: claim moves gift_unclaimed -> gift_claimed and survives an erased auth user';
end;
$$;

-- ---------------------------------------------------------------------------
-- TEST 27d — operator-only. DESIGN.md §13: no number about how many people kept
-- something may be reachable from a browser, by anybody, ever.
-- ---------------------------------------------------------------------------
do $$
begin
  if has_function_privilege('anon', 'public.adoption_counts(timestamptz)', 'EXECUTE') then
    raise exception 'TEST 27d FAIL: anon may execute adoption_counts';
  end if;
  if has_function_privilege('authenticated', 'public.adoption_counts(timestamptz)', 'EXECUTE') then
    raise exception 'TEST 27d FAIL: authenticated may execute adoption_counts';
  end if;
  if not has_function_privilege('service_role', 'public.adoption_counts(timestamptz)', 'EXECUTE') then
    raise exception 'TEST 27d FAIL: service_role cannot execute adoption_counts';
  end if;
  raise notice 'TEST 27d PASS: adoption_counts is service_role only — anon and authenticated are refused at the GRANT';
end;
$$;
