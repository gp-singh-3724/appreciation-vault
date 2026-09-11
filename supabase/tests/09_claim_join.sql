-- ============================================================================
-- 09_claim_join.sql — the two doors of 0013.
--
--   TEST 33  DOOR A. my_past_recipients() takes no parameter and answers only
--            about the caller's own collections; a second collection aimed at a
--            past recipient lands in the SAME vault with ZERO rows moved and no
--            new person or vault; targeting someone you never collected for is
--            42501, from your account and from anybody else's; the third
--            party's person row is not renamed.
--   TEST 34  THE PREVIEW. claim_vault answers AV004 for an account that already
--            has a vault; the preview then says what would move — and moves
--            nothing, spends nothing and writes nothing, twice over. A revoked
--            link previews 42501.
--   TEST 35  THE JOIN. Exactly that collection's items move, the source vault
--            is emptied, the bodies arrive intact and readable by the new
--            owner, the contributors' relationship rows come with them, the
--            moved rows carry a DESTINATION-vault stamp so an ordinary delta
--            pull delivers them, one manifest is written, the link is spent, a
--            second join is AV003 and a sibling link finds nothing to join.
--            AV004 is never raised by claim_join.
--   TEST 36  THE RESEAL. A sealed body is never moved by an UPDATE of vault_id.
--            An empty reseal set aborts the whole join (55006); so does a
--            partial one, a wrong key_version, and an entry naming an item that
--            is not a sealed item of the move. A destination with no active key
--            is P0002. Nothing moves in any of those cases. With the correct
--            set the row lands carrying the destination's active version.
--   TEST 37  THE UNDO. Everything the manifest names goes home, the link is
--            usable again, a replay is a no-op, and no product session can call
--            it.
--   TEST 38  The class checks: claim_join_bodies is service_role ONLY (the
--            CLAIM-JOIN-CONTRACT.md amendment), undo_collection_join is
--            service_role only, my_past_recipients has zero parameters, the
--            preview is STABLE, and nothing 0013 adds is anon-executable.
--
-- tests/06 TEST 25 (a spent link cannot re-claim after the bound auth user is
-- deleted) and tests/03 TEST 12 (no unintended anon-executable definer
-- function) are the two rules 0013 was most able to break. Both still run in
-- their own files; nothing here weakens either.
--
-- Numbering continues from tests/08 (TEST 32). Bodies are invented fixtures.
-- Sessions switch with SET ROLE plus request.jwt.claim.sub, as tests/05 does.
-- ============================================================================
\set ON_ERROR_STOP on
\pset pager off
\pset tuples_only on

insert into auth.users (id, email) values
  ('09090909-0909-0909-0909-090909090909', 'organizer09@example.test'),
  ('09000001-0000-0000-0000-000000000001', 'joiner09@example.test'),
  ('09000002-0000-0000-0000-000000000002', 'other09@example.test'),
  ('09000003-0000-0000-0000-000000000003', 'stranger09@example.test')
on conflict do nothing;

-- The organizer, with a vault of their own (o/_server/data.ts bootstrapPerson).
insert into public.person (id, auth_user_id, display_name, timezone, locale) values
  ('aaaaaaaa-0009-0000-0000-00000000a001',
   '09090909-0909-0909-0909-090909090909', 'Organizer09', 'Asia/Kolkata', 'en'),
  -- THE JOINER: an account that already holds a vault with something in it.
  -- This is the whole precondition of Door B, and it is the state every
  -- organizer and every self-seeder is already in.
  ('aaaaaaaa-0009-0000-0000-00000000a002',
   '09000001-0000-0000-0000-000000000001', 'Joiner09', 'Asia/Kolkata', 'en'),
  ('aaaaaaaa-0009-0000-0000-00000000a003',
   '09000002-0000-0000-0000-000000000002', 'Other09', 'Asia/Kolkata', 'en')
on conflict do nothing;

insert into public.vault (id, owner_person_id) values
  ('bbbbbbbb-0009-0000-0000-00000000b001', 'aaaaaaaa-0009-0000-0000-00000000a001'),
  ('bbbbbbbb-0009-0000-0000-00000000b002', 'aaaaaaaa-0009-0000-0000-00000000a002'),
  ('bbbbbbbb-0009-0000-0000-00000000b003', 'aaaaaaaa-0009-0000-0000-00000000a003')
on conflict do nothing;

-- One note of the joiner's own, so their account is not empty and stays
-- distinguishable from everything the join brings in.
insert into public.item (id, vault_id, type, author_person_id, authored_by_owner,
                         provenance, body, prompt_id, revealed_at)
values ('cccccccc-0009-0000-0000-00000000c001',
        'bbbbbbbb-0009-0000-0000-00000000b002', 'note',
        'aaaaaaaa-0009-0000-0000-00000000a002', true, 'self',
        jsonb_build_object('what_happened', 'a note of my own',
                           'why_it_mattered', 'mine, before any of this'),
        'self.note', clock_timestamp());

create temporary table t09 (k text primary key, v text);
grant select, insert, update on t09 to anon, authenticated;

-- ===========================================================================
-- Setup: the organizer runs a collection for someone who has never signed in.
-- Two contributors write; both messages are approved and revealed, which is
-- the state a recipient is in when they follow the reveal link and are asked
-- whether to keep the messages.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '09090909-0909-0909-0909-090909090909', false) \g /dev/null
do $$
declare v_coll uuid; v_secret text; v_id uuid; v_rev text;
begin
  v_coll := public.create_collection('Meera09', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 3, '09:00', null, true);
  select l.secret into v_secret from public.create_collection_link(v_coll, null, 200) l;
  select l.link_id, l.secret into v_id, v_rev
    from public.create_recipient_link(v_coll) l;
  insert into t09 values ('c1', v_coll::text), ('c1secret', v_secret),
                         ('l1', v_id::text), ('l1secret', v_rev);
end;
$$;
reset role;

set role anon;
do $$
declare v_secret text := (select t09.v from t09 where k = 'c1secret');
begin
  perform public.submit_contribution(v_secret, 'anchor.showed_up',
            'you drove four hours in the rain', 'nobody else would have', 'Aunt09');
  perform public.submit_contribution(v_secret, 'anchor.showed_up',
            'you sat with me at the hospital', 'I was not alone', 'Cousin09');
end;
$$;
reset role;

-- Approved and revealed: the ordinary end state of a collection, reached here
-- directly because the scheduler is tests/03's subject, not this file's.
update public.item
   set moderation_state = 'approved', revealed_at = clock_timestamp()
 where collection_id = (select t09.v from t09 where k = 'c1')::uuid;

do $$
declare v_coll uuid := (select t09.v from t09 where k = 'c1')::uuid;
begin
  insert into t09
  select 'p1', c.recipient_person_id::text from public.collection c where c.id = v_coll;
  insert into t09
  select 'f1', c.recipient_vault_id::text from public.collection c where c.id = v_coll;
end;
$$;

-- ===========================================================================
-- TEST 33 — DOOR A: a second collection for the same person, in the same vault
--
-- 0008 §4 removed the INSERT policy and the INSERT grant on public.collection
-- because "the inserter is the organizer" said nothing about the recipient: any
-- authenticated account could open a collection into ANY vault whose (vault id,
-- owner person id) pair it knew, and a past organizer knows exactly that pair
-- for everyone they ever collected for. Door A must not reopen that, so the
-- scope check lives inside create_collection and is tested from both sides.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '09090909-0909-0909-0909-090909090909', false) \g /dev/null
do $$
declare
  v_p1     uuid := (select t09.v from t09 where k = 'p1')::uuid;
  v_f1     uuid := (select t09.v from t09 where k = 'f1')::uuid;
  n        int;
  v_vault  uuid;
  v_count  int;
  v_name   text;
begin
  select count(*) into n from public.my_past_recipients();
  if n <> 1 then
    raise exception 'TEST 33a FAIL: my_past_recipients() returned % rows, expected 1', n;
  end if;
  select r.vault_id, r.collection_count, r.display_name
    into v_vault, v_count, v_name
    from public.my_past_recipients() r where r.person_id = v_p1;
  if v_vault is distinct from v_f1 or v_count <> 1 or v_name <> 'Meera09' then
    raise exception 'TEST 33a FAIL: past recipient row is (%, %, %)', v_vault, v_count, v_name;
  end if;
  raise notice 'TEST 33a PASS: my_past_recipients() names the caller''s own recipient, her vault and her one collection';
end;
$$;

-- The census taken immediately before Door A fires, so "zero rows moved" is a
-- measurement and not a belief.
do $$
declare
  v_f1 uuid := (select t09.v from t09 where k = 'f1')::uuid;
begin
  insert into t09
  values ('persons_before', (select count(*) from public.person)::text),
         ('vaults_before',  (select count(*) from public.vault)::text),
         ('f1items_before', (select count(*) from public.item where vault_id = v_f1)::text),
         ('f1stamp_before', (select max(updated_at) from public.item where vault_id = v_f1)::text);
end;
$$;

do $$
declare
  v_p1    uuid := (select t09.v from t09 where k = 'p1')::uuid;
  v_f1    uuid := (select t09.v from t09 where k = 'f1')::uuid;
  v_c2    uuid;
  v_coll  public.collection%rowtype;
  n       int;
begin
  v_c2 := public.create_collection('IGNORED NAME', 'Asia/Kolkata', 'en', 'birthday',
                                   current_date + 370, '09:00', null, true,
                                   v_p1);
  insert into t09 values ('c2', v_c2::text);

  select * into v_coll from public.collection where id = v_c2;
  if v_coll.recipient_person_id is distinct from v_p1 then
    raise exception 'TEST 33b FAIL: Door A minted a new person (%)', v_coll.recipient_person_id;
  end if;
  if v_coll.recipient_vault_id is distinct from v_f1 then
    raise exception 'TEST 33b FAIL: Door A did not land in the existing vault (%)',
      v_coll.recipient_vault_id;
  end if;

  select count(*) into n from public.person;
  if n <> (select t09.v from t09 where k = 'persons_before')::int then
    raise exception 'TEST 33b FAIL: Door A inserted a person row';
  end if;
  select count(*) into n from public.vault;
  if n <> (select t09.v from t09 where k = 'vaults_before')::int then
    raise exception 'TEST 33b FAIL: Door A inserted a vault';
  end if;

  -- ZERO ROWS MOVE. Not a row, and not a stamp: an item that had been touched
  -- would have a new updated_at and would re-enter every client's delta.
  select count(*) into n from public.item where vault_id = v_f1;
  if n <> (select t09.v from t09 where k = 'f1items_before')::int then
    raise exception 'TEST 33b FAIL: the vault''s item count changed';
  end if;
  if (select max(updated_at)::text from public.item where vault_id = v_f1)
     is distinct from (select t09.v from t09 where k = 'f1stamp_before') then
    raise exception 'TEST 33b FAIL: Door A re-stamped an item';
  end if;
  raise notice 'TEST 33b PASS: a second collection lands in the SAME vault, with no new person, no new vault and not one row moved or re-stamped';
end;
$$;

do $$
declare
  v_joiner uuid := 'aaaaaaaa-0009-0000-0000-00000000a002';
begin
  -- Someone this organizer has never collected for.
  begin
    perform public.create_collection('x', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 5, '09:00', null, true, v_joiner);
    raise exception 'TEST 33c FAIL: a collection was created into a stranger''s vault';
  exception when sqlstate '42501' then null; end;

  -- And a person id that does not exist at all answers identically.
  begin
    perform public.create_collection('x', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 5, '09:00', null, true,
                                     '00000000-0000-0000-0000-0000000000ff');
    raise exception 'TEST 33c FAIL: a made-up person id was accepted';
  exception when sqlstate '42501' then null; end;
end;
$$;
reset role;

-- ...and from the other organizer's session, who knows the (vault, person) pair
-- because it is on their own screens for their own recipients.
set role authenticated;
select set_config('request.jwt.claim.sub', '09000002-0000-0000-0000-000000000002', false) \g /dev/null
do $$
declare v_p1 uuid := (select t09.v from t09 where k = 'p1')::uuid; n int;
begin
  begin
    perform public.create_collection('x', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 5, '09:00', null, true, v_p1);
    raise exception 'TEST 33c FAIL: another organizer wrote into Meera09''s vault';
  exception when sqlstate '42501' then null; end;

  select count(*) into n from public.my_past_recipients();
  if n <> 0 then
    raise exception 'TEST 33c FAIL: my_past_recipients() leaked % rows to another organizer', n;
  end if;
  raise notice 'TEST 33c PASS: Door A refuses a person the caller never collected for (42501), from their own session and from another organizer''s, and my_past_recipients() is empty for a stranger';
end;
$$;
reset role;

do $$
begin
  if (select display_name from public.person
       where id = (select t09.v from t09 where k = 'p1')::uuid) <> 'Meera09' then
    raise exception 'TEST 33d FAIL: Door A renamed a third party''s person row';
  end if;
  raise notice 'TEST 33d PASS: p_recipient_name is ignored in the Door A branch — a third party''s person row is not renamed from a form field';
end;
$$;

-- ===========================================================================
-- TEST 34 — the preview moves nothing and spends nothing
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
-- NOTE ON WHAT IS ASSERTED WHERE. Inside a `set role authenticated` block every
-- count is filtered by RLS, so "the source vault holds no items" would pass
-- there whether it was true or not. Every claim about what a table actually
-- HOLDS is therefore made in an unprivileged-of-RLS block (reset role, the
-- superuser the throwaway cluster gives us and the same stand-in tests/06 uses
-- for service_role); only claims about what a SESSION CAN SEE are made in role.
do $$
declare
  v_f1 uuid := (select t09.v from t09 where k = 'f1')::uuid;
  v_t  uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v    jsonb;
  n    int;
begin
  -- The precondition of Door B, stated as a fact rather than assumed.
  begin
    perform public.claim_vault((select t09.v from t09 where k = 'l1secret'));
    raise exception 'TEST 34a FAIL: claim_vault adopted into an account that already has a vault';
  exception when sqlstate 'AV004' then null; end;
  raise notice 'TEST 34a PASS: claim_vault is AV004 for an account that already holds a vault';

  v := public.claim_join_preview((select t09.v from t09 where k = 'l1secret'));
  if (v ->> 'ok')::boolean is not true or v ->> 'reason' <> 'joinable' then
    raise exception 'TEST 34b FAIL: preview returned %', v;
  end if;
  if (v ->> 'item_count')::int <> 2
     or (v ->> 'sealed_count')::int <> 0
     or (v ->> 'from_vault_id')::uuid <> v_f1
     or (v ->> 'to_vault_id')::uuid <> v_t
     or (v ->> 'collection_id')::uuid <> (select t09.v from t09 where k = 'c1')::uuid then
    raise exception 'TEST 34b FAIL: preview shape is %', v;
  end if;
  raise notice 'TEST 34b PASS: the preview names the collection, both vaults, two messages and nothing sealed';

  -- Twice is the same as once.
  if public.claim_join_preview((select t09.v from t09 where k = 'l1secret')) ->> 'reason'
     <> 'joinable' then
    raise exception 'TEST 34d FAIL: a second preview answered differently';
  end if;
  raise notice 'TEST 34d PASS: previewing twice answers identically';
end;
$$;
reset role;

do $$
declare
  v_f1 uuid := (select t09.v from t09 where k = 'f1')::uuid;
  n    int;
begin
  select count(*) into n from public.item where vault_id = v_f1;
  if n <> 2 then raise exception 'TEST 34c FAIL: the source vault holds % items, expected 2', n; end if;
  select count(*) into n from public.item
   where vault_id = 'bbbbbbbb-0009-0000-0000-00000000b002';
  if n <> 1 then raise exception 'TEST 34c FAIL: the preview put rows in the destination'; end if;
  if exists (select 1 from public.recipient_link
              where id = (select t09.v from t09 where k = 'l1')::uuid
                and claimed_at is not null) then
    raise exception 'TEST 34c FAIL: the preview spent the link';
  end if;
  if exists (select 1 from public.recovery_event where kind = 'collection_joined') then
    raise exception 'TEST 34c FAIL: the preview wrote a manifest';
  end if;
  raise notice 'TEST 34c PASS: after two previews nothing has moved, the link is unspent and no manifest exists';
end;
$$;

-- A revoked link previews exactly as a missing one does.
set role authenticated;
select set_config('request.jwt.claim.sub', '09090909-0909-0909-0909-090909090909', false) \g /dev/null
do $$
declare v_id uuid; v_secret text;
begin
  select l.link_id, l.secret into v_id, v_secret
    from public.create_recipient_link((select t09.v from t09 where k = 'c1')::uuid) l;
  perform public.revoke_recipient_link(v_id);
  insert into t09 values ('lrevoked', v_secret);
end;
$$;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
do $$
begin
  begin
    perform public.claim_join_preview((select t09.v from t09 where k = 'lrevoked'));
    raise exception 'TEST 34e FAIL: a revoked link previewed';
  exception when sqlstate '42501' then null; end;
  begin
    perform public.claim_join_preview('not-a-secret-at-all');
    raise exception 'TEST 34e FAIL: a nonsense token previewed';
  exception when sqlstate '42501' then null; end;
  raise notice 'TEST 34e PASS: a revoked link and a nonsense token are one answer (42501) — the preview is no oracle';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 35 — the join moves exactly that collection's items, and nothing else
-- ===========================================================================
-- The joiner's cursor as it stands before the join: an ordinary Android delta
-- pull is (updated_at, id) over the DESTINATION vault, so this is the thing the
-- moved rows have to appear after.
do $$
begin
  insert into t09 values
    -- A sync cursor is the PAIR (updated_at, id), not a timestamp: two rows can
    -- share a stamp and a timestamp-only cursor would re-deliver one of them.
    ('cursor', (select max(updated_at) from public.item
                 where vault_id = 'bbbbbbbb-0009-0000-0000-00000000b002')::text),
    ('cursor_id', 'cccccccc-0009-0000-0000-00000000c001'),
    ('body1', (select body::text from public.item
                where collection_id = (select t09.v from t09 where k = 'c1')::uuid
                order by created_at, id limit 1));
end;
$$;

set role authenticated;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
do $$
declare
  v_f1 uuid := (select t09.v from t09 where k = 'f1')::uuid;
  v_t  uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v    jsonb;
  n    int;
begin
  v := public.claim_join((select t09.v from t09 where k = 'l1secret'));
  if (v ->> 'ok')::boolean is not true or v ->> 'reason' <> 'joined'
     or (v ->> 'item_count')::int <> 2 then
    raise exception 'TEST 35a FAIL: claim_join returned %', v;
  end if;
  insert into t09 values ('event', v ->> 'event_id');
  raise notice 'TEST 35a PASS: claim_join joined two messages and never raised AV004 — an account that already has a vault is the point of it';

  -- READABLE, by the new owner, through the ordinary owner policy — which is
  -- what "the messages are yours now" has to mean. These four counts are
  -- deliberately made IN ROLE: they are claims about what this session sees.
  select count(*) into n from public.item i
   where i.vault_id = v_t and i.revealed_at is not null;
  if n <> 3 then raise exception 'TEST 35c FAIL: the owner reads % of 3 items', n; end if;
  if (select body::text from public.item
       where collection_id = (select t09.v from t09 where k = 'c1')::uuid
       order by created_at, id limit 1)
     is distinct from (select t09.v from t09 where k = 'body1') then
    raise exception 'TEST 35c FAIL: a body changed in the move';
  end if;
  select count(*) into n from public.sync_pull(v_t, 'item');
  if n <> 3 then raise exception 'TEST 35c FAIL: sync_pull gives the owner % rows', n; end if;
  raise notice 'TEST 35c PASS: the moved bodies are byte-identical and the new owner reads all three through RLS and sync_pull';

  -- The people who wrote them came too, or sync_people cannot name them.
  select count(*) into n from public.sync_people(v_t);
  if n < 2 then raise exception 'TEST 35d FAIL: sync_people names % people', n; end if;
  raise notice 'TEST 35d PASS: the contributors'' relationship rows moved with their messages, so the vault can still name who wrote what';

  -- THE STAMP. app.touch() was not bypassed, so the moved rows sort after the
  -- joiner's pre-join cursor and an ordinary delta pull delivers them.
  select count(*) into n
    from public.sync_pull(v_t, 'item',
                          (select t09.v from t09 where k = 'cursor')::timestamptz,
                          (select t09.v from t09 where k = 'cursor_id')::uuid);
  if n <> 2 then
    raise exception 'TEST 35e FAIL: an ordinary delta pull from the pre-join cursor returned % rows, expected the 2 moved ones', n;
  end if;
  raise notice 'TEST 35e PASS: the moved rows took a DESTINATION-vault stamp — a delta pull from the device''s old cursor delivers exactly the two new messages';

  -- A second join on the same link, and a sibling link for the same collection.
  begin
    perform public.claim_join((select t09.v from t09 where k = 'l1secret'));
    raise exception 'TEST 35g FAIL: the same link joined twice';
  exception when sqlstate 'AV003' then null; end;
  raise notice 'TEST 35g PASS: a second join on a spent link is AV003';
end;
$$;
reset role;

do $$
declare v jsonb; n int; v_f1 uuid := (select t09.v from t09 where k = 'f1')::uuid;
  v_t uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
begin
  select count(*) into n from public.item where vault_id = v_f1;
  if n <> 0 then raise exception 'TEST 35b FAIL: % items left behind', n; end if;
  select count(*) into n from public.item where vault_id = v_t;
  if n <> 3 then raise exception 'TEST 35b FAIL: destination holds % items, expected 3', n; end if;
  select count(*) into n from public.item
   where vault_id = v_t and collection_id = (select t09.v from t09 where k = 'c1')::uuid;
  if n <> 2 then raise exception 'TEST 35b FAIL: % of the collection''s items arrived', n; end if;
  select count(*) into n from public.relationship where vault_id = v_f1;
  if n <> 0 then raise exception 'TEST 35b FAIL: % relationship rows left behind', n; end if;
  select count(*) into n from public.relationship where vault_id = v_t;
  if n <> 2 then raise exception 'TEST 35b FAIL: destination holds % relationship rows', n; end if;
  raise notice 'TEST 35b PASS: exactly the collection''s two items and their two contributor rows moved, the source vault is empty, and the joiner''s own note is untouched beside them';

  select count(*) into n from public.recovery_event
   where kind = 'collection_joined'
     and collection_id = (select t09.v from t09 where k = 'c1')::uuid
     and from_vault_id = v_f1
     and to_vault_id = 'bbbbbbbb-0009-0000-0000-00000000b002';
  if n <> 1 then raise exception 'TEST 35f FAIL: % manifests written, expected 1', n; end if;
  select manifest into v from public.recovery_event
   where id = (select t09.v from t09 where k = 'event')::uuid;
  if jsonb_array_length(v -> 'items') <> 2 then
    raise exception 'TEST 35f FAIL: the manifest names % items', jsonb_array_length(v -> 'items');
  end if;
  if not exists (select 1 from public.recipient_link
                  where id = (select t09.v from t09 where k = 'l1')::uuid
                    and claimed_at is not null) then
    raise exception 'TEST 35f FAIL: the join did not spend the link';
  end if;
  raise notice 'TEST 35f PASS: one manifest names the collection, both vaults and every item that moved, and the link is spent';
end;
$$;

-- A sibling link, minted after the join, finds nothing left to take.
set role authenticated;
select set_config('request.jwt.claim.sub', '09090909-0909-0909-0909-090909090909', false) \g /dev/null
do $$
declare v_secret text;
begin
  select l.secret into v_secret
    from public.create_recipient_link((select t09.v from t09 where k = 'c1')::uuid) l;
  insert into t09 values ('l1b', v_secret);
end;
$$;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.claim_join_preview((select t09.v from t09 where k = 'l1b'));
  if v ->> 'reason' <> 'nothing_to_join' then
    raise exception 'TEST 35h FAIL: a sibling link after the join previewed %', v;
  end if;
  v := public.claim_join((select t09.v from t09 where k = 'l1b'));
  if v ->> 'reason' <> 'nothing_to_join' then
    raise exception 'TEST 35h FAIL: a sibling link after the join returned %', v;
  end if;
end;
$$;
reset role;

do $$
begin
  if exists (select 1 from public.recipient_link l
              where l.token_hash = app.hash_secret((select t09.v from t09 where k = 'l1b'))
                and l.claimed_at is not null) then
    raise exception 'TEST 35h FAIL: a nothing-to-join spent the link';
  end if;
  raise notice 'TEST 35h PASS: a sibling link after the join is nothing_to_join, and a join that takes nothing spends nothing';
end;
$$;

-- ===========================================================================
-- TEST 36 — THE RESEAL
--
-- crypto/envelope.ts binds (vault_id, item_id, key_version) into the AAD of
-- every sealed body, so the instant vault_id changes the ciphertext in that row
-- stops opening. A join that moved a sealed row by UPDATE would therefore not
-- migrate a message — it would destroy it, silently, and nobody would find out
-- until a birthday. Every branch below is a way that could happen, and every
-- one of them must leave the rows exactly where they were.
--
-- SQL cannot verify an AES-GCM tag, so "the body still decrypts" is asserted
-- here as the property that makes decryption possible and whose absence makes
-- it impossible: after the move the row's (vault_id, id, body_key_version)
-- triple is the one the destination ciphertext was sealed under. The GCM half
-- is web/src/lib/server/recovery/reseal.ts's, under node --test.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '09090909-0909-0909-0909-090909090909', false) \g /dev/null
do $$
declare v_coll uuid; v_secret text; v_rev text;
begin
  v_coll := public.create_collection('Sealed09', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 9, '09:00', null, true);
  select l.secret into v_secret from public.create_collection_link(v_coll, null, 200) l;
  select l.secret into v_rev from public.create_recipient_link(v_coll) l;
  insert into t09 values ('c4', v_coll::text), ('c4secret', v_secret), ('l4secret', v_rev);
end;
$$;
reset role;

set role anon;
do $$
declare v_secret text := (select t09.v from t09 where k = 'c4secret');
begin
  perform public.submit_contribution(v_secret, 'anchor.showed_up',
            'the plaintext one', 'no envelope here', 'Friend09A');
  perform public.submit_contribution(v_secret, 'anchor.showed_up',
            'the one that gets sealed', 'this body becomes ciphertext', 'Friend09B');
end;
$$;
reset role;

update public.item
   set moderation_state = 'approved', revealed_at = clock_timestamp()
 where collection_id = (select t09.v from t09 where k = 'c4')::uuid;

do $$
declare
  v_coll uuid := (select t09.v from t09 where k = 'c4')::uuid;
  v_f4   uuid;
  v_item uuid;
begin
  select c.recipient_vault_id into v_f4 from public.collection c where c.id = v_coll;
  insert into t09 values ('f4', v_f4::text);

  -- A source key for the gift vault. 61 bytes is what the development wrapper
  -- actually produces (1 + 12 + 32 + 16); the column refuses anything under 56
  -- precisely so a plaintext DEK cannot be stored here by mistake.
  perform public.vault_key_provision(
    v_f4,
    decode(repeat('ab', 61), 'hex'),
    'local-dev:aes-256-gcm', 'dev-root',
    jsonb_build_object('vault_id', v_f4::text, 'key_version', '1'));

  -- Seal the second message by hand. item_body_exactly_one (0001) means the
  -- plaintext goes in the same statement.
  select i.id into v_item from public.item i
   where i.collection_id = v_coll
   order by i.created_at desc, i.id desc limit 1;
  update public.item
     set body = null, body_sealed = decode(repeat('11', 48), 'hex'), body_key_version = 1
   where id = v_item;
  insert into t09 values ('sealed_item', v_item::text);
  insert into t09
  select 'plain_item', i.id::text from public.item i
   where i.collection_id = v_coll and i.id <> v_item;
end;
$$;

set role authenticated;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
do $$
declare
  v_f4     uuid := (select t09.v from t09 where k = 'f4')::uuid;
  v_t      uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v_sealed uuid := (select t09.v from t09 where k = 'sealed_item')::uuid;
  v_plain  uuid := (select t09.v from t09 where k = 'plain_item')::uuid;
  v_token  text := (select t09.v from t09 where k = 'l4secret');
  v        jsonb;
  n        int;
begin
  v := public.claim_join_preview(v_token);
  if (v ->> 'item_count')::int <> 2 or (v ->> 'sealed_count')::int <> 1 then
    raise exception 'TEST 36a FAIL: the preview counted % items, % sealed',
      v ->> 'item_count', v ->> 'sealed_count';
  end if;

  -- 1. NO RESEAL SET AT ALL. The plaintext item could have moved on its own;
  --    it must not, because half a collection is worse than none of it.
  begin
    perform public.claim_join(v_token, '[]'::jsonb);
    raise exception 'TEST 36a FAIL: a sealed body was moved with no reseal';
  exception when sqlstate '55006' then null; end;

  -- 2. A SET THAT COVERS THE WRONG ITEM — the plaintext one. The same statement
  --    that re-parents writes body_sealed, so this would overwrite a readable
  --    body with arbitrary ciphertext.
  begin
    perform public.claim_join(v_token, jsonb_build_array(jsonb_build_object(
      'item_id', v_plain, 'sealed', '\x1111', 'key_version', 1)));
    raise exception 'TEST 36a FAIL: a reseal entry named a plaintext item and was accepted';
  exception when sqlstate '55006' then null; end;

  -- 3. THE DESTINATION HAS NO ACTIVE KEY. Exactly vault_key_apply_reseal's
  --    answer, for exactly its reason.
  begin
    perform public.claim_join(v_token, jsonb_build_array(jsonb_build_object(
      'item_id', v_sealed, 'sealed', '\x2222', 'key_version', 1)));
    raise exception 'TEST 36a FAIL: a body was resealed into a vault with no active key';
  exception when sqlstate 'P0002' then null; end;
end;
$$;
reset role;

-- Nothing moved in any of the three.
do $$
declare
  v_f4    uuid := (select t09.v from t09 where k = 'f4')::uuid;
  v_t     uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v_token text := (select t09.v from t09 where k = 'l4secret');
  n       int;
begin
  select count(*) into n from public.item where vault_id = v_f4;
  if n <> 2 then raise exception 'TEST 36a FAIL: a refused join moved rows (% left)', n; end if;
  select count(*) into n from public.item where vault_id = v_t;
  if n <> 3 then raise exception 'TEST 36a FAIL: a refused join put % rows in the destination', n; end if;
  if exists (select 1 from public.recipient_link l
              where l.token_hash = app.hash_secret(v_token) and l.claimed_at is not null) then
    raise exception 'TEST 36a FAIL: a refused join spent the link';
  end if;
  raise notice 'TEST 36a PASS: an empty reseal set, a set naming a plaintext item and a destination with no active key all abort the WHOLE join — nothing moved, nothing spent';
end;
$$;

-- Give the destination a key, then get the version wrong.
do $$
begin
  perform public.vault_key_provision(
    'bbbbbbbb-0009-0000-0000-00000000b002',
    decode(repeat('cd', 61), 'hex'),
    'local-dev:aes-256-gcm', 'dev-root',
    jsonb_build_object('vault_id', 'bbbbbbbb-0009-0000-0000-00000000b002',
                       'key_version', '1'));
end;
$$;

set role authenticated;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
do $$
declare
  v_f4     uuid := (select t09.v from t09 where k = 'f4')::uuid;
  v_t      uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v_sealed uuid := (select t09.v from t09 where k = 'sealed_item')::uuid;
  v_token  text := (select t09.v from t09 where k = 'l4secret');
  v        jsonb;
  n        int;
  v_row    public.item%rowtype;
begin
  -- The source's version, not the destination's active one. This is the exact
  -- guard vault_key_apply_reseal makes, and 55006 is its code.
  begin
    perform public.claim_join(v_token, jsonb_build_array(jsonb_build_object(
      'item_id', v_sealed, 'sealed', '\x3333', 'key_version', 2)));
    raise exception 'TEST 36b FAIL: a body was written at a version that is not the destination''s active one';
  exception when sqlstate '55006' then null; end;
end;
$$;
reset role;

do $$
declare v_f4 uuid := (select t09.v from t09 where k = 'f4')::uuid; n int;
begin
  select count(*) into n from public.item where vault_id = v_f4;
  if n <> 2 then raise exception 'TEST 36b FAIL: the refused join moved rows (% left)', n; end if;
  raise notice 'TEST 36b PASS: a reseal at any version but the destination''s ACTIVE one is 55006, and nothing moves';
end;
$$;

set role authenticated;
select set_config('request.jwt.claim.sub', '09000001-0000-0000-0000-000000000001', false) \g /dev/null
do $$
declare
  v_sealed uuid := (select t09.v from t09 where k = 'sealed_item')::uuid;
  v_token  text := (select t09.v from t09 where k = 'l4secret');
  v        jsonb;
begin
  -- And now, correctly. `sealed` travels as the Postgres bytea hex literal the
  -- web tier produces (crypto/envelope.ts toPgBytea: '\x' + hex).
  v := public.claim_join(v_token, jsonb_build_array(jsonb_build_object(
    'item_id', v_sealed, 'sealed', '\x' || repeat('77', 48),
    'key_version', 1)));
  if v ->> 'reason' <> 'joined' or (v ->> 'sealed_count')::int <> 1 then
    raise exception 'TEST 36c FAIL: the correct reseal returned %', v;
  end if;
end;
$$;
reset role;

do $$
declare
  v_f4     uuid := (select t09.v from t09 where k = 'f4')::uuid;
  v_t      uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v_sealed uuid := (select t09.v from t09 where k = 'sealed_item')::uuid;
  n        int;
  v_row    public.item%rowtype;
begin
  select * into v_row from public.item where id = v_sealed;
  if v_row.vault_id is distinct from v_t then
    raise exception 'TEST 36c FAIL: the sealed row did not move';
  end if;
  if v_row.body_key_version <> 1 then
    raise exception 'TEST 36c FAIL: the moved row carries version %', v_row.body_key_version;
  end if;
  if v_row.body_sealed is distinct from decode(repeat('77', 48), 'hex') then
    raise exception 'TEST 36c FAIL: the moved row does not carry the resealed ciphertext';
  end if;
  if v_row.body is not null then
    raise exception 'TEST 36c FAIL: the moved row carries a plaintext body as well';
  end if;
  -- The triple that IS the AAD: destination vault, same item id, destination's
  -- active version. An item that satisfies this is one the web tier can open.
  if not exists (select 1 from app.vault_key k
                  where k.vault_id = v_row.vault_id
                    and k.version = v_row.body_key_version and k.state = 'active') then
    raise exception 'TEST 36c FAIL: the moved row''s key version is not the destination''s active key';
  end if;
  select count(*) into n from public.item where vault_id = v_f4;
  if n <> 0 then raise exception 'TEST 36c FAIL: % rows left behind', n; end if;
  raise notice 'TEST 36c PASS: with a complete reseal the whole collection moves, and the sealed row lands under the destination vault''s ACTIVE key with its item id unchanged — the AAD triple a reader needs';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 37 — the undo puts back exactly what moved
-- ===========================================================================
do $$
declare
  v_event uuid := (select t09.v from t09 where k = 'event')::uuid;
  v_f1    uuid := (select t09.v from t09 where k = 'f1')::uuid;
  v_t     uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v       jsonb;
  n       int;
begin
  v := public.undo_collection_join(v_event);
  if (v ->> 'ok')::boolean is not true or v ->> 'reason' <> 'undone'
     or (v ->> 'item_count')::int <> 2 then
    raise exception 'TEST 37a FAIL: the undo returned %', v;
  end if;

  select count(*) into n from public.item where vault_id = v_f1;
  if n <> 2 then raise exception 'TEST 37a FAIL: % of 2 items went home', n; end if;
  select count(*) into n from public.relationship where vault_id = v_f1;
  if n <> 2 then raise exception 'TEST 37a FAIL: % of 2 relationship rows went home', n; end if;

  -- Exactly what moved, and nothing else: the joiner keeps their own note and
  -- everything the OTHER join (TEST 36) brought in.
  select count(*) into n from public.item where vault_id = v_t;
  if n <> 3 then
    raise exception 'TEST 37a FAIL: the destination holds % items after the undo, expected its own note plus the sealed collection', n;
  end if;
  if not exists (select 1 from public.item
                  where id = 'cccccccc-0009-0000-0000-00000000c001' and vault_id = v_t) then
    raise exception 'TEST 37a FAIL: the undo took the joiner''s own note';
  end if;

  if exists (select 1 from public.recipient_link
              where id = (select t09.v from t09 where k = 'l1')::uuid
                and claimed_at is not null) then
    raise exception 'TEST 37a FAIL: the undo left the link spent';
  end if;
  if not exists (select 1 from public.recovery_event
                  where kind = 'collection_join_undone'
                    and manifest ->> 'undoes' = v_event::text) then
    raise exception 'TEST 37a FAIL: the undo wrote no audit row';
  end if;
  raise notice 'TEST 37a PASS: the undo returns exactly the rows the manifest names, leaves every other row alone, and makes the link usable again';

  v := public.undo_collection_join(v_event);
  if v ->> 'reason' <> 'already_undone' then
    raise exception 'TEST 37b FAIL: a replayed undo returned %', v;
  end if;
  select count(*) into n from public.item where vault_id = v_f1;
  if n <> 2 then raise exception 'TEST 37b FAIL: the replay moved rows'; end if;
  raise notice 'TEST 37b PASS: replaying the undo is a no-op that reports success';
end;
$$;

-- ===========================================================================
-- TEST 38 — the class checks
-- ===========================================================================
do $$
declare p oid; n int;
begin
  -- THE AMENDMENT. claim_join_bodies returns wrapped_dek, wrap_alg and
  -- kms_key_id, and `authenticated` in this stack is any holder of a user JWT,
  -- a browser's included. It is service_role and nothing else.
  select oid into p from pg_proc
   where proname = 'claim_join_bodies' and pronamespace = 'public'::regnamespace;
  if p is null then raise exception 'TEST 38a FAIL: claim_join_bodies is missing'; end if;
  if has_function_privilege('anon', p, 'EXECUTE')
     or has_function_privilege('authenticated', p, 'EXECUTE') then
    raise exception 'TEST 38a FAIL: claim_join_bodies is executable by anon or authenticated — key material is one fetch from a browser';
  end if;
  if not has_function_privilege('service_role', p, 'EXECUTE') then
    raise exception 'TEST 38a FAIL: claim_join_bodies is not executable by service_role';
  end if;

  select oid into p from pg_proc
   where proname = 'undo_collection_join' and pronamespace = 'public'::regnamespace;
  if has_function_privilege('anon', p, 'EXECUTE')
     or has_function_privilege('authenticated', p, 'EXECUTE') then
    raise exception 'TEST 38a FAIL: undo_collection_join is reachable from a product session';
  end if;
  raise notice 'TEST 38a PASS: claim_join_bodies and undo_collection_join are service_role only';

  -- Door A's security shape is that there is nothing to forge.
  select pronargs into n from pg_proc
   where proname = 'my_past_recipients' and pronamespace = 'public'::regnamespace;
  if n <> 0 then
    raise exception 'TEST 38b FAIL: my_past_recipients takes % parameters; it must take none', n;
  end if;
  raise notice 'TEST 38b PASS: my_past_recipients() takes no parameter of any kind — there is no name, id or prefix to forge';

  -- create_collection must be ONE function, or every eight-argument call is
  -- ambiguous and /o/new stops working (tests/03 TEST 11 reads the same thing).
  select count(*) into n from pg_proc
   where proname = 'create_collection' and pronamespace = 'public'::regnamespace;
  if n <> 1 then
    raise exception 'TEST 38c FAIL: % create_collection overloads exist; calls become ambiguous', n;
  end if;

  -- The preview declares itself read-only, and that declaration is what lets
  -- PostgREST serve it in a READ ONLY transaction (0008 §1).
  if (select provolatile from pg_proc
       where proname = 'claim_join_preview' and pronamespace = 'public'::regnamespace) <> 's' then
    raise exception 'TEST 38c FAIL: claim_join_preview is not STABLE';
  end if;
  raise notice 'TEST 38c PASS: create_collection is a single unambiguous function and claim_join_preview is STABLE';

  -- The class check of 0005 §1, applied to 0013's own additions.
  if exists (select 1 from pg_proc p2
              where p2.pronamespace = 'public'::regnamespace
                and p2.prosecdef
                and has_function_privilege('anon', p2.oid, 'EXECUTE')
                and p2.proname in ('my_past_recipients', 'create_collection',
                                   'claim_join_preview', 'claim_join',
                                   'claim_join_bodies', 'undo_collection_join')) then
    raise exception 'TEST 38d FAIL: a 0013 function is anon-executable';
  end if;
  if exists (select 1 from pg_proc p2
              where p2.pronamespace in ('public'::regnamespace, 'app'::regnamespace)
                and p2.proname in ('my_past_recipients', 'create_collection',
                                   'claim_join_preview', 'claim_join',
                                   'claim_join_bodies', 'undo_collection_join',
                                   'join_authority')
                and not (p2.prosecdef
                         and coalesce(array_to_string(p2.proconfig, ','), '') like '%search_path=%')) then
    raise exception 'TEST 38d FAIL: a 0013 function is not SECURITY DEFINER with search_path set';
  end if;
  raise notice 'TEST 38d PASS: nothing 0013 adds is anon-executable, and every one of its functions is SECURITY DEFINER with search_path set';
end;
$$;

-- ===========================================================================
-- TEST 39 — claim_join_bodies hands back SEALED rows only, and is audited
--
-- The undo above left the first collection back in its own vault with its link
-- unspent, so it can be sealed and read through the service-role path the web
-- tier actually uses. Two properties matter and both are the contract's:
--
--   * only sealed rows come back. A plaintext body has no AAD to invalidate,
--     SQL moves it unaided, and a message crossing this boundary for no reason
--     is a message that did not need to leave Postgres.
--   * the audit row names the ACTING PERSON, not just the database role —
--     "my whole vault was opened" is a thing an owner should be able to be told
--     the truth about (TECH.md §6.2).
-- ===========================================================================
do $$
declare
  v_f1    uuid := (select t09.v from t09 where k = 'f1')::uuid;
  v_t     uuid := 'bbbbbbbb-0009-0000-0000-00000000b002';
  v_item  uuid;
  v_row   record;
  n       int;
begin
  perform public.vault_key_provision(
    v_f1, decode(repeat('ef', 61), 'hex'), 'local-dev:aes-256-gcm', 'dev-root',
    jsonb_build_object('vault_id', v_f1::text, 'key_version', '1'));

  select i.id into v_item from public.item i
   where i.vault_id = v_f1 order by i.created_at, i.id limit 1;
  update public.item
     set body = null, body_sealed = decode(repeat('5a', 40), 'hex'), body_key_version = 1
   where id = v_item;

  select count(*) into n
    from public.claim_join_bodies((select t09.v from t09 where k = 'l1secret'), v_t);
  if n <> 1 then
    raise exception 'TEST 39 FAIL: claim_join_bodies returned % rows; exactly the one sealed body was expected', n;
  end if;

  select * into v_row
    from public.claim_join_bodies((select t09.v from t09 where k = 'l1secret'), v_t);
  if v_row.item_id is distinct from v_item then
    raise exception 'TEST 39 FAIL: the wrong item came back';
  end if;
  if v_row.body is not null then
    raise exception 'TEST 39 FAIL: a plaintext body crossed the service-role boundary';
  end if;
  if v_row.body_sealed is distinct from decode(repeat('5a', 40), 'hex')
     or v_row.body_key_version <> 1
     or v_row.wrapped_dek is distinct from decode(repeat('ef', 61), 'hex')
     or v_row.wrap_alg <> 'local-dev:aes-256-gcm' then
    raise exception 'TEST 39 FAIL: the SOURCE vault''s key material did not come back beside the body';
  end if;

  select count(*) into n from app.key_access_audit a
   where a.purpose = 'join'
     and a.vault_id = v_f1
     and a.actor_person_id = 'aaaaaaaa-0009-0000-0000-00000000a002'
     and a.collection_id = (select t09.v from t09 where k = 'c1')::uuid;
  if n < 2 then
    raise exception 'TEST 39 FAIL: % audit rows for two calls', n;
  end if;
  raise notice 'TEST 39 PASS: claim_join_bodies returns only the SEALED bodies with the source vault''s key material, and audits every call as purpose=join against the acting person';
end;
$$;

\echo ''
\echo 'ALL TESTS PASSED (09)'
