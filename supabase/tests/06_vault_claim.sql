-- ============================================================================
-- 06_vault_claim.sql — the claim path of 0010: a recipient with no account
-- brings the vault create_collection made for them into their own session.
--
--   TEST 20  claim_vault. Before the claim the claimant's session reads
--            nothing; anon cannot call it; a wrong token is refused; an
--            account that already holds content is refused (AV004) and
--            nothing moves; the right token binds the account once and the
--            session then reads the vault and sync_pull returns the revealed
--            items (and not the pending one); a replay is 'already_yours'; a
--            stranger presenting the same leaked token afterwards is refused
--            (AV003) and still reads nothing; the organizer sees "claimed by
--            <email>" and a stranger cannot ask.
--   TEST 21  Revocation. A revoked reveal link neither resolves nor claims;
--            only the organizer can mint or revoke.
--   TEST 22  Recovery code: issued by the owner, redeemed from a fresh
--            account, the old session loses the vault, the new one has it,
--            the displacement is audited, and a replay is 'no_such_code'.
--   TEST 23  Handover code: minted by the organizer with the web's exact call
--            shape, refused for a recipient who already has an account,
--            superseded by a re-mint, redeemed through claim_vault, and never
--            opens the reveal.
--   TEST 24  The class checks: nothing new is anon-executable, the recovery
--            tables have no grants, recipient_link.token_hash is in no grant.
--   TEST 25  The bound auth user is deleted (person.auth_user_id is ON DELETE
--            SET NULL). A person row that has ever been adopted is NOT claim
--            authority again: the spent link and an unspent sibling are both
--            AV003 from a fresh account, which reads nothing; the way back is
--            RUNBOOK §5.3 (service_role adopt_person), after which the same
--            link is 'already_yours' for that account only.
--
-- Numbering continues from tests/05 (TEST 19). Bodies are invented fixtures.
-- Sessions switch with SET ROLE plus request.jwt.claim.sub, as tests/05 does.
-- ============================================================================
\set ON_ERROR_STOP on
\pset pager off
\pset tuples_only on

-- Fixtures of our own. The organizer has an account; every claimant below is
-- a brand-new auth user, exactly as a magic-link sign-in produces.
insert into auth.users (id, email) values
  ('66666666-6666-6666-6666-666666666666', 'organizer06@example.test'),
  ('77777777-7777-7777-7777-777777777777', 'claimant06@example.test'),
  ('88888888-8888-8888-8888-888888888888', 'stranger06@example.test'),
  ('99999999-9999-9999-9999-999999999999', 'busy06@example.test'),
  ('60606060-6060-6060-6060-606060606060', 'renewed06@example.test'),
  ('50505050-5050-5050-5050-505050505050', 'handover06@example.test'),
  ('c0c0c0c0-c0c0-c0c0-c0c0-c0c0c0c0c0c0', 'latecomer06@example.test'),
  ('d0d0d0d0-d0d0-d0d0-d0d0-d0d0d0d0d0d0', 'afterdelete06@example.test'),
  ('e0e0e0e0-e0e0-e0e0-e0e0-e0e0e0e0e0e0', 'repaired06@example.test')
on conflict do nothing;

-- The organizer.
insert into public.person (id, auth_user_id, display_name, timezone, locale)
values ('aaaaaaaa-0000-0000-0000-00000000a066',
        '66666666-6666-6666-6666-666666666666', 'Organizer06', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id)
values ('bbbbbbbb-0000-0000-0000-00000000b066', 'aaaaaaaa-0000-0000-0000-00000000a066')
on conflict do nothing;

-- A stranger who signed in normally: the bootstrap gave them an EMPTY person
-- row and vault (o/_server/data.ts bootstrapPerson).
insert into public.person (id, auth_user_id, display_name, timezone, locale)
values ('aaaaaaaa-0000-0000-0000-00000000a088',
        '88888888-8888-8888-8888-888888888888', 'Stranger06', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id)
values ('bbbbbbbb-0000-0000-0000-00000000b088', 'aaaaaaaa-0000-0000-0000-00000000a088')
on conflict do nothing;

-- An account that already holds content: one note of its own.
insert into public.person (id, auth_user_id, display_name, timezone, locale)
values ('aaaaaaaa-0000-0000-0000-00000000a099',
        '99999999-9999-9999-9999-999999999999', 'Busy06', 'Asia/Kolkata', 'en')
on conflict do nothing;
insert into public.vault (id, owner_person_id)
values ('bbbbbbbb-0000-0000-0000-00000000b099', 'aaaaaaaa-0000-0000-0000-00000000a099')
on conflict do nothing;
insert into public.item (vault_id, type, author_person_id, authored_by_owner, provenance, body, prompt_id)
values ('bbbbbbbb-0000-0000-0000-00000000b099', 'note', 'aaaaaaaa-0000-0000-0000-00000000a099',
        true, 'self',
        jsonb_build_object('what_happened', 'a note of my own', 'why_it_mattered', 'mine'),
        'self.note');

create temporary table t06 (k text primary key, v text);
grant select, insert, update on t06 to authenticated;

-- ===========================================================================
-- Setup: the organizer runs a collection for someone who has never signed in.
-- create_collection (0005) mints the recipient's person and vault with no
-- account behind them — the exact gap this file is about.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v_coll uuid; v_secret text;
begin
  v_coll := public.create_collection('Priya', 'Asia/Kolkata', 'en', 'birthday',
                                     current_date + 3, '09:00', null, true);
  select l.secret into v_secret from public.create_collection_link(v_coll, null, 200) l;
  insert into t06 values ('coll', v_coll::text), ('csecret', v_secret);
end;
$$;
reset role;

do $$
declare
  v_coll uuid := (select t06.v from t06 where k = 'coll')::uuid;
  v_c    public.collection%rowtype;
  vx jsonb; vy jsonb;
begin
  select * into v_c from public.collection where id = v_coll;
  if exists (select 1 from public.person where id = v_c.recipient_person_id
                                           and auth_user_id is not null) then
    raise exception 'TEST 20 setup FAIL: create_collection bound the recipient to an account';
  end if;
  insert into t06 values ('rperson', v_c.recipient_person_id::text),
                         ('rvault',  v_c.recipient_vault_id::text);

  vx := public.submit_contribution((select t06.v from t06 where k = 'csecret'),
          'anchor.showed_up', 'approved before the birthday', 'x', 'Friend X');
  vy := public.submit_contribution((select t06.v from t06 where k = 'csecret'),
          'anchor.good_at', 'still pending on the birthday', 'y', 'Friend Y');
  insert into t06 values ('x', vx ->> 'item_id'), ('y', vy ->> 'item_id');
end;
$$;

-- The organizer approves X, leaves Y pending, and the clock reveals.
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
begin
  perform public.moderate_item((select t06.v from t06 where k = 'x')::uuid, 'approved');
end;
$$;
reset role;

do $$
declare v_coll uuid := (select t06.v from t06 where k = 'coll')::uuid; v jsonb;
begin
  update public.collection set state = 'scheduled' where id = v_coll;
  v := app.execute_reveal(v_coll);
  if (v ->> 'revealed')::int <> 1 or (v ->> 'outstanding')::int <> 1 then
    raise exception 'TEST 20 setup FAIL: reveal reported %', v;
  end if;
end;
$$;

-- The organizer mints the reveal link — the recipient's proof of possession.
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v_id uuid; v_secret text; v jsonb;
begin
  select l.link_id, l.secret into v_id, v_secret
    from public.create_recipient_link((select t06.v from t06 where k = 'coll')::uuid) l;
  if v_secret is null or length(v_secret) < 32 then
    raise exception 'TEST 20 setup FAIL: create_recipient_link returned no secret';
  end if;
  insert into t06 values ('l1', v_id::text), ('l1secret', v_secret);

  v := public.collection_claim_status((select t06.v from t06 where k = 'coll')::uuid);
  if (v ->> 'claimed')::boolean or v ->> 'claimed_by_email' is not null then
    raise exception 'TEST 20 setup FAIL: claim status before any claim was %', v;
  end if;
end;
$$;
reset role;

-- The secret is never stored: only its hash is on the row.
do $$
begin
  if not exists (select 1 from public.recipient_link
                  where id = (select t06.v from t06 where k = 'l1')::uuid
                    and token_hash = app.hash_secret((select t06.v from t06 where k = 'l1secret'))
                    and kind = 'reveal' and claimed_at is null) then
    raise exception 'TEST 20 setup FAIL: recipient_link row does not carry the hash of the minted secret';
  end if;
end;
$$;

-- ===========================================================================
-- TEST 20a — before the claim, the claimant's session reads nothing
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
declare v_vault uuid := (select t06.v from t06 where k = 'rvault')::uuid; n1 int; n2 int; n3 int;
begin
  select count(*) into n1 from public.vault where id = v_vault;
  select count(*) into n2 from public.item  where vault_id = v_vault;
  select count(*) into n3 from public.sync_pull(v_vault, 'item');
  if n1 <> 0 or n2 <> 0 or n3 <> 0 then
    raise exception 'TEST 20a FAIL: unclaimed session saw vault=% items=% sync=%', n1, n2, n3;
  end if;
  raise notice 'TEST 20a PASS: before the claim the claimant reads no vault, no item, no sync row';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 20b — anon cannot claim
-- ===========================================================================
do $$
begin
  if has_function_privilege('anon', 'public.claim_vault(text)', 'EXECUTE') then
    raise exception 'TEST 20b FAIL: anon may execute claim_vault';
  end if;
end;
$$;
set role anon;
select set_config('request.jwt.claim.sub', '', false) \g /dev/null
do $$
begin
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l1secret'));
    raise exception 'TEST 20b FAIL: anon claimed a vault';
  exception when insufficient_privilege then null; end;
  raise notice 'TEST 20b PASS: anon is refused claim_vault at the GRANT (42501)';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 20c — a wrong token is refused, one answer (42501)
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
begin
  begin
    perform public.claim_vault('not-a-link-at-all');
    raise exception 'TEST 20c FAIL: a wrong token claimed a vault';
  exception when insufficient_privilege then null; end;
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'csecret'));
    raise exception 'TEST 20c FAIL: the CONTRIBUTOR link claimed a vault';
  exception when insufficient_privilege then null; end;
  raise notice 'TEST 20c PASS: a wrong token and the contributor link are both 42501';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 20d — an account that already holds content is refused (AV004) and
-- nothing moves: the link is not spent, the person stays unbound.
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '99999999-9999-9999-9999-999999999999', false) \g /dev/null
do $$
begin
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l1secret'));
    raise exception 'TEST 20d FAIL: an account with content was allowed to claim';
  exception when sqlstate 'AV004' then null; end;
end;
$$;
reset role;
do $$
begin
  if exists (select 1 from public.person where id = (select t06.v from t06 where k = 'rperson')::uuid
                                           and auth_user_id is not null) then
    raise exception 'TEST 20d FAIL: the refused claim bound the person';
  end if;
  if exists (select 1 from public.recipient_link where id = (select t06.v from t06 where k = 'l1')::uuid
                                                   and claimed_at is not null) then
    raise exception 'TEST 20d FAIL: the refused claim spent the link';
  end if;
  if (select auth_user_id from public.person where id = 'aaaaaaaa-0000-0000-0000-00000000a099')
     <> '99999999-9999-9999-9999-999999999999' then
    raise exception 'TEST 20d FAIL: the refused claim released the caller''s own account';
  end if;
  raise notice 'TEST 20d PASS: account_not_empty is AV004; link unspent, person unbound, caller intact';
end;
$$;

-- ===========================================================================
-- TEST 20e — the right token, from a fresh account: bound once
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.claim_vault((select t06.v from t06 where k = 'l1secret'));
  if not (v ->> 'ok')::boolean or v ->> 'reason' <> 'adopted' then
    raise exception 'TEST 20e FAIL: claim returned %', v;
  end if;
  if v ->> 'vault_id' <> (select t06.v from t06 where k = 'rvault')
     or v ->> 'person_id' <> (select t06.v from t06 where k = 'rperson') then
    raise exception 'TEST 20e FAIL: claim bound the wrong rows: %', v;
  end if;
  if v ->> 'released_person_id' is not null then
    raise exception 'TEST 20e FAIL: a caller with no person row released %', v ->> 'released_person_id';
  end if;
end;
$$;
reset role;
do $$
declare v_person uuid := (select t06.v from t06 where k = 'rperson')::uuid;
begin
  if (select auth_user_id from public.person where id = v_person)
     is distinct from '77777777-7777-7777-7777-777777777777' then
    raise exception 'TEST 20e FAIL: person.auth_user_id is not the claimant';
  end if;
  if not exists (select 1 from public.recipient_link
                  where id = (select t06.v from t06 where k = 'l1')::uuid and claimed_at is not null) then
    raise exception 'TEST 20e FAIL: the link was not marked claimed';
  end if;
  if (select count(*) from public.recovery_event
       where person_id = v_person and kind = 'claim_redeemed'
         and actor_auth_user_id = '77777777-7777-7777-7777-777777777777'
         and prior_auth_user_id is null
         and link_id = (select t06.v from t06 where k = 'l1')::uuid) <> 1 then
    raise exception 'TEST 20e FAIL: no claim_redeemed audit row naming the link';
  end if;
  raise notice 'TEST 20e PASS: the reveal link bound auth.uid() to the recipient once, audited';
end;
$$;

-- ===========================================================================
-- TEST 20f — after the claim, the same session reads the vault, and
-- sync_pull returns the revealed item and NOT the pending one
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
declare
  v_vault uuid := (select t06.v from t06 where k = 'rvault')::uuid;
  n_vault int; n_item int; n_sync int; n_coll int;
  v_ids   text[];
begin
  select count(*) into n_vault from public.vault where id = v_vault;
  select count(*) into n_item  from public.item  where vault_id = v_vault;
  select count(*), array_agg(x ->> 'id') into n_sync, v_ids
    from public.sync_pull(v_vault, 'item') x;
  select count(*) into n_coll from public.collection where recipient_vault_id = v_vault;

  if n_vault <> 1 then raise exception 'TEST 20f FAIL: claimant sees % vault rows', n_vault; end if;
  if n_item <> 1 then raise exception 'TEST 20f FAIL: claimant sees % items (expected the 1 revealed)', n_item; end if;
  if n_sync <> 1 or v_ids[1] <> (select t06.v from t06 where k = 'x') then
    raise exception 'TEST 20f FAIL: sync_pull returned % rows: %', n_sync, v_ids;
  end if;
  if (select t06.v from t06 where k = 'y') = any (v_ids) then
    raise exception 'TEST 20f FAIL: the pending item reached the claimant';
  end if;
  if n_coll <> 1 then raise exception 'TEST 20f FAIL: claimant sees % of the revealed collection', n_coll; end if;
  if app.current_person_id() <> (select t06.v from t06 where k = 'rperson')::uuid then
    raise exception 'TEST 20f FAIL: current_person_id() is not the recipient';
  end if;
  raise notice 'TEST 20f PASS: after the claim the session reads the vault; sync_pull returns the revealed item only';
end;
$$;

-- ===========================================================================
-- TEST 20g — a replayed form is 'already_yours', not a second binding
-- ===========================================================================
reset role;
do $$
begin
  insert into t06 values ('events_before',
    (select count(*) from public.recovery_event
      where person_id = (select t06.v from t06 where k = 'rperson')::uuid)::text);
end;
$$;
set role authenticated;
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.claim_vault((select t06.v from t06 where k = 'l1secret'));
  if not (v ->> 'ok')::boolean or v ->> 'reason' <> 'already_yours' then
    raise exception 'TEST 20g FAIL: replay returned %', v;
  end if;
end;
$$;
reset role;
do $$
declare n_after int;
begin
  select count(*) into n_after from public.recovery_event
   where person_id = (select t06.v from t06 where k = 'rperson')::uuid;
  if n_after <> (select t06.v from t06 where k = 'events_before')::int then
    raise exception 'TEST 20g FAIL: replay wrote audit rows (% now)', n_after;
  end if;
  raise notice 'TEST 20g PASS: replay is already_yours and writes nothing';
end;
$$;

-- ===========================================================================
-- TEST 20h — the same token, leaked, presented by a stranger AFTER the
-- claim: refused (AV003), the stranger still reads nothing, nothing moved
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '88888888-8888-8888-8888-888888888888', false) \g /dev/null
do $$
declare v_vault uuid := (select t06.v from t06 where k = 'rvault')::uuid; n int;
begin
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l1secret'));
    raise exception 'TEST 20h FAIL: a second claim with the same token succeeded';
  exception when sqlstate 'AV003' then null; end;
  select count(*) into n from public.item where vault_id = v_vault;
  if n <> 0 then raise exception 'TEST 20h FAIL: the stranger reads % items', n; end if;
  select count(*) into n from public.sync_pull(v_vault, 'item');
  if n <> 0 then raise exception 'TEST 20h FAIL: sync_pull gave the stranger % rows', n; end if;
end;
$$;
reset role;
do $$
begin
  if (select auth_user_id from public.person where id = (select t06.v from t06 where k = 'rperson')::uuid)
     <> '77777777-7777-7777-7777-777777777777' then
    raise exception 'TEST 20h FAIL: the stranger''s refused claim moved the binding';
  end if;
  if (select auth_user_id from public.person where id = 'aaaaaaaa-0000-0000-0000-00000000a088')
     <> '88888888-8888-8888-8888-888888888888' then
    raise exception 'TEST 20h FAIL: the stranger''s own account was released';
  end if;
  raise notice 'TEST 20h PASS: second claim with the leaked token is AV003; stranger reads nothing; bindings unchanged';
end;
$$;

-- ===========================================================================
-- TEST 20i — the organizer sees "claimed by <email>"; a stranger cannot ask
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.collection_claim_status((select t06.v from t06 where k = 'coll')::uuid);
  if not (v ->> 'claimed')::boolean
     or v ->> 'claimed_by_email' <> 'claimant06@example.test'
     or v ->> 'claimed_via' <> 'reveal'
     or (v ->> 'claimed_at') is null then
    raise exception 'TEST 20i FAIL: claim status was %', v;
  end if;
end;
$$;
select set_config('request.jwt.claim.sub', '88888888-8888-8888-8888-888888888888', false) \g /dev/null
do $$
begin
  begin
    perform public.collection_claim_status((select t06.v from t06 where k = 'coll')::uuid);
    raise exception 'TEST 20i FAIL: a stranger read the claim status';
  exception when insufficient_privilege then null; end;
  raise notice 'TEST 20i PASS: organizer sees claimed-by email and kind; a stranger gets 42501';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 21a — a revoked link neither resolves nor claims; a live one resolves
-- to ids only, service_role/none only
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v_id uuid; v_secret text;
begin
  select l.link_id, l.secret into v_id, v_secret
    from public.create_recipient_link((select t06.v from t06 where k = 'coll')::uuid) l;
  insert into t06 values ('l2', v_id::text), ('l2secret', v_secret);
  perform public.revoke_recipient_link(v_id);
  perform public.revoke_recipient_link(v_id);   -- idempotent
  if has_function_privilege('authenticated', 'public.resolve_recipient_link(text)', 'EXECUTE') then
    raise exception 'TEST 21a FAIL: authenticated may execute resolve_recipient_link';
  end if;
end;
$$;
reset role;
do $$
declare v jsonb;
begin
  if not exists (select 1 from public.recipient_link
                  where id = (select t06.v from t06 where k = 'l2')::uuid and revoked_at is not null) then
    raise exception 'TEST 21a FAIL: revoke_recipient_link did not revoke';
  end if;
  begin
    perform public.resolve_recipient_link((select t06.v from t06 where k = 'l2secret'));
    raise exception 'TEST 21a FAIL: a revoked link resolved';
  exception when insufficient_privilege then null; end;

  v := public.resolve_recipient_link((select t06.v from t06 where k = 'l1secret'));
  if v ->> 'collection_id' <> (select t06.v from t06 where k = 'coll')
     or v ->> 'vault_id' <> (select t06.v from t06 where k = 'rvault')
     or v ->> 'person_id' <> (select t06.v from t06 where k = 'rperson')
     or not (v ->> 'person_claimed')::boolean
     or v ? 'display_name' or v ? 'body' or v ? 'email' then
    raise exception 'TEST 21a FAIL: resolve returned %', v;
  end if;
end;
$$;
set role authenticated;
select set_config('request.jwt.claim.sub', 'c0c0c0c0-c0c0-c0c0-c0c0-c0c0c0c0c0c0', false) \g /dev/null
do $$
begin
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l2secret'));
    raise exception 'TEST 21a FAIL: a revoked link claimed';
  exception when insufficient_privilege then null; end;
  raise notice 'TEST 21a PASS: revoked link is 42501 to resolve and to claim; live link resolves to ids only';
end;
$$;
reset role;

-- ===========================================================================
-- TEST 21b — only the organizer mints or revokes
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '88888888-8888-8888-8888-888888888888', false) \g /dev/null
do $$
begin
  begin
    perform public.create_recipient_link((select t06.v from t06 where k = 'coll')::uuid);
    raise exception 'TEST 21b FAIL: a stranger minted a recipient link';
  exception when insufficient_privilege then null; end;
  begin
    perform public.revoke_recipient_link((select t06.v from t06 where k = 'l1')::uuid);
    raise exception 'TEST 21b FAIL: a stranger revoked a recipient link';
  exception when insufficient_privilege then null; end;
  begin
    perform public.create_vault_claim((select t06.v from t06 where k = 'coll')::uuid,
                                      sha256(convert_to('stranger', 'UTF8')), null);
    raise exception 'TEST 21b FAIL: a stranger minted a handover code';
  exception when insufficient_privilege then null; end;
end;
$$;
reset role;
do $$
begin
  if exists (select 1 from public.recipient_link
              where id = (select t06.v from t06 where k = 'l1')::uuid and revoked_at is not null) then
    raise exception 'TEST 21b FAIL: the live link was revoked by a stranger';
  end if;
  raise notice 'TEST 21b PASS: mint, revoke and handover are 42501 for a non-organizer';
end;
$$;

-- ===========================================================================
-- TEST 22 — the recovery code: the owner saves one, loses the mailbox,
-- signs in fresh and redeems it
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.issue_recovery_code(sha256(convert_to('code06', 'UTF8')));
  if not (v ->> 'ok')::boolean then raise exception 'TEST 22 setup FAIL: issue %', v; end if;
  v := public.recovery_factors();
  if not (v ->> 'ok')::boolean or not (v ->> 'has_recovery_code')::boolean
     or not (v ->> 'has_email')::boolean or v ? 'email' then
    raise exception 'TEST 22 setup FAIL: factors %', v;
  end if;
end;
$$;
-- The fresh account: no person row, nothing at all.
select set_config('request.jwt.claim.sub', '60606060-6060-6060-6060-606060606060', false) \g /dev/null
do $$
declare v jsonb; n int;
begin
  v := public.redeem_recovery_code(sha256(convert_to('wrong', 'UTF8')));
  if (v ->> 'ok')::boolean or v ->> 'reason' <> 'no_such_code' then
    raise exception 'TEST 22 FAIL: wrong code returned %', v;
  end if;
  v := public.redeem_recovery_code(sha256(convert_to('code06', 'UTF8')));
  if not (v ->> 'ok')::boolean or v ->> 'reason' <> 'adopted'
     or v ->> 'vault_id' <> (select t06.v from t06 where k = 'rvault') then
    raise exception 'TEST 22 FAIL: redeem returned %', v;
  end if;
  select count(*) into n from public.item where vault_id = (select t06.v from t06 where k = 'rvault')::uuid;
  if n <> 1 then raise exception 'TEST 22 FAIL: the recovered session sees % items', n; end if;
  v := public.redeem_recovery_code(sha256(convert_to('code06', 'UTF8')));
  if (v ->> 'ok')::boolean then raise exception 'TEST 22 FAIL: the code was redeemable twice: %', v; end if;
end;
$$;
-- The old session has lost the vault.
select set_config('request.jwt.claim.sub', '77777777-7777-7777-7777-777777777777', false) \g /dev/null
do $$
declare n int; v jsonb;
begin
  select count(*) into n from public.item where vault_id = (select t06.v from t06 where k = 'rvault')::uuid;
  if n <> 0 then raise exception 'TEST 22 FAIL: the displaced session still sees % items', n; end if;
  v := public.recovery_factors();
  if (v ->> 'ok')::boolean then raise exception 'TEST 22 FAIL: displaced session still has a person: %', v; end if;
end;
$$;
-- The organizer's view follows the binding.
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v jsonb;
begin
  v := public.collection_claim_status((select t06.v from t06 where k = 'coll')::uuid);
  if v ->> 'claimed_by_email' <> 'renewed06@example.test' or v ->> 'claimed_via' <> 'recovery_code' then
    raise exception 'TEST 22 FAIL: claim status after recovery was %', v;
  end if;
end;
$$;
reset role;
do $$
begin
  if not exists (select 1 from public.recovery_event
                  where person_id = (select t06.v from t06 where k = 'rperson')::uuid
                    and kind = 'code_redeemed'
                    and actor_auth_user_id = '60606060-6060-6060-6060-606060606060'
                    and prior_auth_user_id = '77777777-7777-7777-7777-777777777777') then
    raise exception 'TEST 22 FAIL: the displacement was not audited';
  end if;
  raise notice 'TEST 22 PASS: recovery code moves the vault to a fresh account, displaces and audits, is spent once';
end;
$$;

-- ===========================================================================
-- TEST 23 — the handover code, in the web's exact call shape
-- ===========================================================================
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v_coll2 uuid; v jsonb;
begin
  -- A recipient who already has an account: refused at mint time.
  v := public.create_vault_claim((select t06.v from t06 where k = 'coll')::uuid,
                                 sha256(convert_to('HANDOVERA', 'UTF8')), null);
  if (v ->> 'ok')::boolean or v ->> 'reason' <> 'already_has_account' then
    raise exception 'TEST 23 FAIL: handover for a claimed recipient returned %', v;
  end if;

  -- A second collection, a second recipient with no account.
  v_coll2 := public.create_collection('Arjun', 'Asia/Kolkata', 'en', 'birthday',
                                      current_date + 5, '09:00', null, true);
  insert into t06 values ('coll2', v_coll2::text);

  v := public.create_vault_claim(v_coll2, sha256(convert_to('HANDOVERA', 'UTF8')), null);
  if not (v ->> 'ok')::boolean then raise exception 'TEST 23 FAIL: first handover %', v; end if;
  -- Re-minting supersedes: only ever one live handover code.
  v := public.create_vault_claim(v_coll2, sha256(convert_to('HANDOVERB', 'UTF8')), null);
  if not (v ->> 'ok')::boolean then raise exception 'TEST 23 FAIL: second handover %', v; end if;
end;
$$;
select set_config('request.jwt.claim.sub', '50505050-5050-5050-5050-505050505050', false) \g /dev/null
do $$
declare v jsonb; v_c public.collection%rowtype;
begin
  begin
    perform public.claim_vault('HANDOVERA');
    raise exception 'TEST 23 FAIL: the superseded handover code claimed';
  exception when insufficient_privilege then null; end;
  -- The web passes normaliseCode(typed) as p_reveal_token; sha256 of that is
  -- exactly the p_code_hash it minted with (code.ts codeHashHex).
  v := public.claim_vault('HANDOVERB');
  if not (v ->> 'ok')::boolean or v ->> 'reason' <> 'adopted' then
    raise exception 'TEST 23 FAIL: handover claim returned %', v;
  end if;
  select * into v_c from public.collection where id = (select t06.v from t06 where k = 'coll2')::uuid;
  -- A surprise collection stays invisible to its recipient until it reveals.
  if v_c.id is not null then
    raise exception 'TEST 23 FAIL: claimant sees an unrevealed surprise collection';
  end if;
  if app.current_person_id() is null then
    raise exception 'TEST 23 FAIL: handover did not bind a person';
  end if;
end;
$$;
reset role;
do $$
begin
  begin
    perform public.resolve_recipient_link('HANDOVERB');
    raise exception 'TEST 23 FAIL: a handover code opened the reveal';
  exception when insufficient_privilege then null; end;
  raise notice 'TEST 23 PASS: handover code refused for a claimed recipient, superseded by re-mint, redeemed via claim_vault, never opens the reveal';
end;
$$;

-- ===========================================================================
-- TEST 24 — the class checks
-- ===========================================================================
do $$
declare leaky text; fn text;
begin
  select string_agg(p.oid::regprocedure::text, ', ') into leaky
    from pg_proc p
   where p.pronamespace in ('public'::regnamespace, 'app'::regnamespace)
     and p.proname in ('claim_vault', 'create_recipient_link', 'resolve_recipient_link',
                       'revoke_recipient_link', 'create_vault_claim', 'collection_claim_status',
                       'issue_recovery_code', 'revoke_recovery_code', 'redeem_recovery_code',
                       'recovery_factors', 'adopt_person')
     and (has_function_privilege('anon', p.oid, 'EXECUTE')
          or (p.proname in ('adopt_person', 'resolve_recipient_link')
              and has_function_privilege('authenticated', p.oid, 'EXECUTE')));
  if leaky is not null then
    raise exception 'TEST 24 FAIL: over-granted: %', leaky;
  end if;

  for fn in select p.oid::regprocedure::text from pg_proc p
             where p.pronamespace in ('public'::regnamespace, 'app'::regnamespace)
               and p.proname in ('claim_vault', 'create_recipient_link', 'resolve_recipient_link',
                                 'revoke_recipient_link', 'create_vault_claim',
                                 'collection_claim_status', 'issue_recovery_code',
                                 'revoke_recovery_code', 'redeem_recovery_code',
                                 'recovery_factors', 'adopt_person')
               and not (p.prosecdef and coalesce(array_to_string(p.proconfig, ','), '') like '%search_path=%')
  loop
    raise exception 'TEST 24 FAIL: % is not SECURITY DEFINER with search_path set', fn;
  end loop;

  if has_table_privilege('anon', 'public.recovery_code', 'SELECT')
     or has_table_privilege('authenticated', 'public.recovery_code', 'SELECT')
     or has_table_privilege('anon', 'public.recovery_event', 'SELECT')
     or has_table_privilege('authenticated', 'public.recovery_event', 'SELECT')
     or has_table_privilege('anon', 'public.recipient_link', 'SELECT') then
    raise exception 'TEST 24 FAIL: a recovery table is readable by anon or authenticated';
  end if;
  if has_column_privilege('authenticated', 'public.recipient_link', 'token_hash', 'SELECT')
     or has_column_privilege('authenticated', 'public.recipient_link', 'person_id', 'SELECT') then
    raise exception 'TEST 24 FAIL: recipient_link.token_hash or person_id is in a grant';
  end if;
  if not has_column_privilege('authenticated', 'public.recipient_link', 'revoked_at', 'SELECT') then
    raise exception 'TEST 24 FAIL: the organizer cannot list their recipient links';
  end if;
  if exists (select 1 from pg_class c join pg_namespace n on n.oid = c.relnamespace
              where n.nspname = 'public' and c.relkind = 'r' and not c.relrowsecurity
                and c.relname in ('recipient_link', 'recovery_code', 'recovery_event')) then
    raise exception 'TEST 24 FAIL: RLS is not enabled on every 0010 table';
  end if;
  raise notice 'TEST 24 PASS: no 0010 function is anon-executable, adopt_person/resolve are service_role only, recovery tables have no grants, token_hash is in no grant';
end;
$$;

-- ===========================================================================
-- TEST 25 — the bound auth user is deleted; the person row does not become
-- claim authority again
--
-- person.auth_user_id is `references auth.users on delete set null` (0001).
-- Admin/dashboard/GDPR erasure of the recipient's auth user therefore leaves
-- the person row looking exactly as it did before the first claim. "Claimed
-- ONCE" must survive that: a leaked reveal link — the spent one or an unspent
-- sibling — must not adopt the vault a second time. The way back is the
-- recovery code or RUNBOOK §5.3, never the link.
--
-- State on entry: rperson is bound to 60606060 (TEST 22 displaced 77777777),
-- l1 is spent (claimed_at set), l2 is revoked.
-- ===========================================================================
-- An unspent sibling link, minted before the deletion.
set role authenticated;
select set_config('request.jwt.claim.sub', '66666666-6666-6666-6666-666666666666', false) \g /dev/null
do $$
declare v_id uuid; v_secret text;
begin
  select l.link_id, l.secret into v_id, v_secret
    from public.create_recipient_link((select t06.v from t06 where k = 'coll')::uuid) l;
  insert into t06 values ('l3', v_id::text), ('l3secret', v_secret);
end;
$$;
reset role;

do $$
declare v_person uuid := (select t06.v from t06 where k = 'rperson')::uuid;
begin
  if (select auth_user_id from public.person where id = v_person)
     is distinct from '60606060-6060-6060-6060-606060606060' then
    raise exception 'TEST 25 setup FAIL: expected rperson bound to the recovered account';
  end if;
  if not exists (select 1 from public.recipient_link
                  where id = (select t06.v from t06 where k = 'l1')::uuid and claimed_at is not null) then
    raise exception 'TEST 25 setup FAIL: l1 is not spent';
  end if;
  if exists (select 1 from public.recipient_link
              where id = (select t06.v from t06 where k = 'l3')::uuid
                and (claimed_at is not null or revoked_at is not null)) then
    raise exception 'TEST 25 setup FAIL: l3 is not a live, unspent link';
  end if;

  -- The erasure.
  delete from auth.users where id = '60606060-6060-6060-6060-606060606060';

  if (select auth_user_id from public.person where id = v_person) is not null then
    raise exception 'TEST 25 setup FAIL: deleting the auth user did not null person.auth_user_id';
  end if;
end;
$$;

-- A fresh account presents the spent link, then the unspent sibling.
set role authenticated;
select set_config('request.jwt.claim.sub', 'd0d0d0d0-d0d0-d0d0-d0d0-d0d0d0d0d0d0', false) \g /dev/null
do $$
declare v_vault uuid := (select t06.v from t06 where k = 'rvault')::uuid; n int;
begin
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l1secret'));
    raise exception 'TEST 25 FAIL: the spent link re-claimed the vault after the auth user was deleted';
  exception when sqlstate 'AV003' then null; end;
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l3secret'));
    raise exception 'TEST 25 FAIL: an unspent sibling link claimed the vault after the auth user was deleted';
  exception when sqlstate 'AV003' then null; end;

  select count(*) into n from public.vault where id = v_vault;
  if n <> 0 then raise exception 'TEST 25 FAIL: the fresh account sees the vault'; end if;
  select count(*) into n from public.item where vault_id = v_vault;
  if n <> 0 then raise exception 'TEST 25 FAIL: the fresh account reads % items', n; end if;
  select count(*) into n from public.sync_pull(v_vault, 'item');
  if n <> 0 then raise exception 'TEST 25 FAIL: sync_pull gave the fresh account % rows', n; end if;
  if app.current_person_id() is not null then
    raise exception 'TEST 25 FAIL: the refused claim bound a person to the fresh account';
  end if;
end;
$$;
reset role;

do $$
declare v_person uuid := (select t06.v from t06 where k = 'rperson')::uuid;
begin
  if (select auth_user_id from public.person where id = v_person) is not null then
    raise exception 'TEST 25 FAIL: a refused claim bound the person';
  end if;
  if exists (select 1 from public.recipient_link
              where id = (select t06.v from t06 where k = 'l3')::uuid and claimed_at is not null) then
    raise exception 'TEST 25 FAIL: the refused claim spent l3';
  end if;
  if exists (select 1 from public.recovery_event
              where person_id = v_person and kind = 'claim_redeemed'
                and actor_auth_user_id = 'd0d0d0d0-d0d0-d0d0-d0d0-d0d0d0d0d0d0') then
    raise exception 'TEST 25 FAIL: a refused claim wrote a claim_redeemed audit row';
  end if;
end;
$$;

-- The door back: RUNBOOK §5.3, the deliberate, logged repair as service_role.
-- (In the throwaway cluster the superuser stands in for service_role, exactly
-- as the runbook's psql session does; adopt_person is not grantable to
-- authenticated, TEST 24.)
select set_config('request.jwt.claim.sub', 'e0e0e0e0-e0e0-e0e0-e0e0-e0e0e0e0e0e0', false) \g /dev/null
do $$
declare v jsonb; v_person uuid := (select t06.v from t06 where k = 'rperson')::uuid;
begin
  v := app.adopt_person(v_person, 'code_redeemed', true);
  if not (v ->> 'ok')::boolean or v ->> 'reason' <> 'adopted' then
    raise exception 'TEST 25 FAIL: RUNBOOK §5.3 repair returned %', v;
  end if;
  if (select auth_user_id from public.person where id = v_person)
     is distinct from 'e0e0e0e0-e0e0-e0e0-e0e0-e0e0e0e0e0e0' then
    raise exception 'TEST 25 FAIL: the repair did not bind the person';
  end if;
end;
$$;
select set_config('request.jwt.claim.sub', '', false) \g /dev/null

-- The repaired account reads the vault, and the same link is 'already_yours'
-- for it — and still AV003 for anyone else.
set role authenticated;
select set_config('request.jwt.claim.sub', 'e0e0e0e0-e0e0-e0e0-e0e0-e0e0e0e0e0e0', false) \g /dev/null
do $$
declare v jsonb; n int;
begin
  select count(*) into n from public.item where vault_id = (select t06.v from t06 where k = 'rvault')::uuid;
  if n <> 1 then raise exception 'TEST 25 FAIL: the repaired account sees % items', n; end if;
  v := public.claim_vault((select t06.v from t06 where k = 'l1secret'));
  if not (v ->> 'ok')::boolean or v ->> 'reason' <> 'already_yours' then
    raise exception 'TEST 25 FAIL: the owner''s replay after repair returned %', v;
  end if;
end;
$$;
select set_config('request.jwt.claim.sub', 'd0d0d0d0-d0d0-d0d0-d0d0-d0d0d0d0d0d0', false) \g /dev/null
do $$
begin
  begin
    perform public.claim_vault((select t06.v from t06 where k = 'l3secret'));
    raise exception 'TEST 25 FAIL: the sibling link claimed after the repair';
  exception when sqlstate 'AV003' then null; end;
  raise notice 'TEST 25 PASS: after the bound auth user is deleted, the spent link and an unspent sibling are AV003 and read nothing; RUNBOOK §5.3 repair binds, then the link is already_yours for the owner only';
end;
$$;
reset role;

\echo ''
\echo 'ALL TESTS PASSED (06)'
