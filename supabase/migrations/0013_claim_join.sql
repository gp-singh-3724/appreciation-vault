-- ============================================================================
-- 0013_claim_join.sql — recurrence: the two doors.
--
-- Implements docs/review/DECISIONS-2026-09-11.md §1 and the RPC contract at
-- CLAIM-JOIN-CONTRACT.md (repo root), including the orchestrator's one
-- non-negotiable amendment (§6 below: claim_join_bodies is service_role only).
--
-- ── THE PROBLEM, IN ONE PARAGRAPH ───────────────────────────────────────────
--
-- public.create_collection (0005) mints a fresh person AND a fresh vault for
-- every collection, unconditionally, while 0001_schema.sql:211 declares one
-- vault per person. Both can only be true if a person receives at most one
-- collection in their life. And because app.adopt_person's emptiness scan
-- (0010 §3) counts collection.organizer_person_id, item.author_person_id and
-- relationship.person_id, this bites in month one: organize one collection and
-- claim_vault answers AV004 for ever; seed your own vault and the same; claim
-- year one and year two tells you, verbatim, to sign in with an address you
-- have not used here before. The first cohort of friends organizing for each
-- other are exactly the people who could never receive.
--
-- ── TWO DOORS, AND WHY EACH STAYS SIMPLE ────────────────────────────────────
--
--   DOOR A (§3)  The organizer points a NEW collection at a person they have
--                already collected for. No claim step, and ZERO ROWS MOVE: the
--                contributions are written straight into the vault that person
--                already holds. This is the year-two birthday.
--
--   DOOR B (§4–§8) A claim by an account that ALREADY holds a vault ends in an
--                explicit, consented, logged, reversible join. This is the
--                only path in the product that moves a row between vaults, so
--                all of the care is here and none of it is anywhere else.
--
-- ── WHAT DOOR B IS NOT ──────────────────────────────────────────────────────
--
-- It is never automatic. The people who hit AV004 today are every organizer and
-- every self-seeder — which is to say precisely the people in the WhatsApp
-- group the link was pasted into. An automatic adoption would therefore serve a
-- LEAKER first: spend the link, lock the real recipient out by AV003, and leave
-- repair as surgical un-re-homing out of a third party's intimate vault. So:
--
--   * claim_join_preview (§5) moves nothing, spends nothing, writes nothing.
--     It exists to render one sentence and one button. It is STABLE and takes
--     no lock, so PostgREST may serve it inside a READ ONLY transaction
--     (0008 §1 is the lesson).
--   * claim_join (§7) happens on a second, deliberate act, and writes ONE
--     recovery_event manifest naming the collection, both vaults, and every row
--     it moved — so undo_collection_join (§8) can put it all back.
--
-- ── THE RESEAL, WHICH IS THE HARD PART ──────────────────────────────────────
--
-- crypto/envelope.ts seals each body under a PER-VAULT data key with AAD
-- binding (vault_id, item_id, key_version). That AAD is the whole return on the
-- envelope design — it is what turns "copy a ciphertext into another vault's
-- row and read it under your own ACL" into a GCM tag failure. It also means a
-- sealed body CANNOT be moved by an UPDATE of vault_id: the instant vault_id
-- changes, the ciphertext in that row stops opening. Not "might". Cannot.
--
-- So claim_join REFUSES to move any item with body_sealed is not null unless
-- p_resealed carries a ciphertext for it, sealed under the DESTINATION vault's
-- ACTIVE key. Guarded exactly like public.vault_key_apply_reseal (0006): wrong
-- key_version → 55006, no active key → P0002. An item with body_sealed and no
-- entry aborts the WHOLE join, and so does an entry naming an item that is not
-- part of it. Never a half-move: a join that moved thirteen of fourteen
-- messages and lost the fourteenth is worse than a join that did not happen,
-- because the fourteenth is gone from the place it used to be and the person
-- has no way to know it existed.
--
-- Nothing in web/ or worker/ seals on ingest today — create_collection
-- provisions no vault key and submit_contribution writes plaintext jsonb — so
-- sealed_count is 0 on every real join and p_resealed is '[]'. The path is
-- built anyway, because the day the reseal pass is switched on must not also be
-- the day Door B starts destroying vaults.
--
-- ── app.touch() IS NOT BYPASSED ─────────────────────────────────────────────
--
-- Every moved row is moved by an ordinary UPDATE, so t_item_touch and its
-- siblings fire and app.stamp() allocates a stamp under the DESTINATION vault's
-- row lock. That is precisely what makes Android's ordinary delta pull deliver
-- the moved rows with no client change (TECH.md §5.1). Writing updated_at by
-- hand here, or disabling the triggers, would put rows into a vault that its
-- device can never see.
--
-- ── WHAT IS DELIBERATELY NOT MOVED, AND WHY ─────────────────────────────────
--
-- The public.collection row stays exactly where it is: recipient_person_id and
-- recipient_vault_id keep naming the gift person and the gift vault. That is
-- not an oversight, it is the security argument.
--
-- t_collection_recipient_owns_vault (0001) means those two columns can only
-- move together. Moving them to the joiner would make public.create_recipient_link
-- mint reveal links naming the JOINER'S OWN person and the joiner's whole
-- vault — organizer-mintable claim authority over a vault full of somebody
-- else's private messages. app.adopt_person would refuse it while the joiner's
-- auth user lives (claimed_by_other), and would NOT refuse it after that auth
-- user is deleted, because a joiner has no claim_redeemed row in the audit
-- trail for the one-shot rule to remember. That is the exact failure mode
-- tests/06 TEST 25 exists to prevent, re-created by the back door.
--
-- The cost of leaving it behind is small and known: sync_pull(to_vault,
-- 'collection') does not carry the joined collection's row, so the joiner's
-- device holds items whose collection_id names a row it does not have. The
-- local schema has no foreign key there (shared/…/db/Item.sq), the reveal
-- machinery keys on collection_id and never on the vault (app.execute_reveal,
-- app.reveal_late_approvals — both verified before this was written), and
-- moderation, late approval and the organizer's own screens are unaffected.
--
-- ── ONE RESIDUAL, SAID PLAINLY ──────────────────────────────────────────────
--
-- A join leaves the gift person row unbound and the gift vault empty, and
-- claim_vault's one-shot rule is NOT extended to know about it (0010's rule is
-- load-bearing and tests/06 TEST 25 proves it; this migration does not touch
-- claim_vault at all). So a leaked sibling link can still claim the EMPTIED
-- person row afterwards. What it gets is an empty vault: the messages are in
-- the joiner's vault, the join is in the audit trail with a manifest, and
-- collection_claim_status still shows the organizer what happened. This is
-- recorded here rather than fixed silently, because the fix touches claim_vault
-- and claim_vault is the one function in this schema that may not drift.
--
-- Conventions are those of 0003: every SECURITY DEFINER function sets
-- search_path = '' and schema-qualifies every reference; nothing is granted to
-- anon (tests/03 TEST 12 enforces the class); no secret is ever RAISEd — the
-- reveal token is hashed in the first statement that touches it; no exception
-- message carries message content, only ids, counts and versions (TECH.md §6).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1. The manifest lives in public.recovery_event
--
-- A join has to be undoable, and "undoable" means a row that says what moved.
-- recovery_event is already the audit of every binding change, it is
-- service_role-only with RLS on and zero policies (0010 §2), and it is one of
-- the three tables app.adopt_person's emptiness scan skips by name — so
-- pointing it at two more vaults cannot make an account look "not empty" and
-- lock somebody out of their own claim.
--
-- Identifiers only, exactly as the table's comment promises. `manifest` is a
-- jsonb object of ids and integer key versions; there is no column here that
-- can hold a body, a name or an address, and there must never be one.
-- ---------------------------------------------------------------------------

alter table public.recovery_event
  drop constraint recovery_event_kind_check;

alter table public.recovery_event
  add constraint recovery_event_kind_check check (kind in (
    'code_issued', 'code_revoked', 'code_redeemed',
    'link_issued', 'link_revoked', 'claim_redeemed',
    -- 0013: a collection was moved into an account that already had a vault,
    -- and the row that says so is the only way back.
    'collection_joined', 'collection_join_undone'));

alter table public.recovery_event
  -- ON DELETE SET NULL throughout: sweeping a vault or a collection must never
  -- take the audit trail with it, and app.adopt_person's scan ignores SET NULL
  -- keys (con.confdeltype <> 'n') as well as this table by name.
  add column collection_id uuid references public.collection (id) on delete set null,
  add column from_vault_id uuid references public.vault (id) on delete set null,
  add column to_vault_id   uuid references public.vault (id) on delete set null,
  add column manifest      jsonb,
  add constraint recovery_event_manifest_shape
    check (manifest is null or jsonb_typeof(manifest) = 'object');

create index recovery_event_join_idx
  on public.recovery_event (collection_id, occurred_at desc)
  where kind in ('collection_joined', 'collection_join_undone');

comment on column public.recovery_event.manifest is
  'The join manifest (0013): item ids with the key_version each body carried '
  'before the move, plus the item_media, media_object and relationship ids that '
  'moved with them. Identifiers and integers only — never content.';

-- ---------------------------------------------------------------------------
-- §2. app.key_access_audit gains a fourth purpose
--
-- claim_join_bodies (§6) is a privileged decrypt: it hands the server wrapped
-- key material for somebody else's vault. TECH.md §6.2 says every one of those
-- is accounted for, so it gets an audit row like open_for_moderation,
-- open_for_export and open_for_abuse_review — with the acting PERSON on it, not
-- just the database role.
-- ---------------------------------------------------------------------------

alter table app.key_access_audit
  drop constraint audit_purpose_valid;

alter table app.key_access_audit
  add constraint audit_purpose_valid
    check (purpose in ('moderation', 'export', 'abuse_review', 'join'));

-- ---------------------------------------------------------------------------
-- §3. DOOR A — target a recipient you have already collected for
--
-- No rows move. The collection is inserted with the recipient's EXISTING person
-- and EXISTING vault, and nothing else in the schema changes.
--
-- 0008 §4 removed the INSERT policy and the INSERT grant on public.collection
-- because "the inserter is the organizer" said nothing about the recipient: any
-- authenticated account could open a collection — and therefore mint links, and
-- therefore an unbounded stream of writes — into ANY vault whose (vault id,
-- owner person id) pair it knew, and a past organizer knows exactly that pair
-- for every recipient they ever had. THIS MUST NOT REOPEN THAT DOOR, so:
--
--   * my_past_recipients() takes NO PARAMETER OF ANY KIND. Not a name, not an
--     id, not a prefix, not a page. It is scoped hard to
--     collection.organizer_person_id = app.current_person_id(), so a forged
--     request tells the caller exactly what they already knew.
--   * create_collection re-verifies p_recipient_person_id against the caller's
--     own collections INSIDE THE FUNCTION and raises 42501 otherwise. A check
--     in a form action is a courtesy; this is the enforcement.
--   * the vault is read off the VERIFIED collection row, never off a parameter,
--     so the function cannot be steered at a vault the caller never created.
-- ---------------------------------------------------------------------------

create function public.my_past_recipients()
returns table (
  person_id              uuid,
  display_name           text,
  timezone               text,
  locale                 text,
  vault_id               uuid,
  last_reveal_local_date date,
  collection_count       integer)
language sql
stable
security definer
set search_path = ''
as $$
  select p.id,
         p.display_name,
         p.timezone,
         p.locale,
         -- The recipient's vault, taken from the caller's OWN collection rows.
         -- Reading it from the caller's collection rather than from public.vault
         -- keeps the scope honest: every row this function returns names a vault
         -- the caller created through create_collection.
         --
         -- It is a GROUP BY key rather than an aggregate because it is constant
         -- per recipient by two independent invariants —
         -- vault_owner_person_id_key (0001, one vault per person) and
         -- t_collection_recipient_owns_vault (0001, the recipient owns the
         -- recipient vault). If those ever stopped holding, this would return
         -- two rows for one person rather than silently pick one of two vaults.
         c.recipient_vault_id,
         max(c.reveal_local_date),
         count(*)::integer
    from public.collection c
    join public.person p on p.id = c.recipient_person_id
   where c.organizer_person_id = app.current_person_id()
     and c.state <> 'cancelled'
   group by p.id, p.display_name, p.timezone, p.locale, c.recipient_vault_id
   order by max(c.reveal_local_date) desc, p.display_name
$$;

comment on function public.my_past_recipients() is
  'The caller''s own past recipients (0013 §3). NO PARAMETERS, deliberately: '
  'scoped to collection.organizer_person_id = app.current_person_id(), so it '
  'discloses only what the organizer already knows and can never be used as a '
  'directory. authenticated only.';

-- The eight-argument signature is DROPPED rather than left beside the new one.
-- Two overloads differing only by a defaulted trailing argument make every
-- eight-argument call ambiguous ("function is not unique"), which would break
-- /o/new and tests/03 TEST 11 (`select oid into p from pg_proc where proname =
-- 'create_collection'` expects exactly one row). PostgREST resolves an RPC by
-- the SET of argument names it is given and honours defaults, so the web's
-- deliberate omission of p_recipient_person_id (o/_server/data.ts) still
-- matches this function.
drop function public.create_collection(
  text, text, text, text, date, time, date, boolean);

create function public.create_collection(
  p_recipient_name      text,
  p_recipient_timezone  text,
  p_recipient_locale    text,
  p_occasion            text,
  p_reveal_local_date   date,
  p_reveal_local_time   time,
  p_deadline_local_date date,
  p_surprise            boolean,
  -- DOOR A. Null is 0005's behaviour, unchanged in every particular.
  p_recipient_person_id uuid default null)
returns uuid
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_organizer uuid := app.current_person_id();
  v_recipient uuid;
  v_vault     uuid;
  v_id        uuid;
begin
  if v_organizer is null then
    raise exception 'no person row for the caller' using errcode = '42501';
  end if;

  if p_recipient_person_id is null then
    -- The recipient exists with no account and never authenticates here.
    insert into public.person (display_name, timezone, locale)
    values (p_recipient_name, p_recipient_timezone, p_recipient_locale)
    returning id into v_recipient;

    insert into public.vault (owner_person_id) values (v_recipient)
    returning id into v_vault;
  else
    -- ── DOOR A: RE-VERIFIED HERE, AND THIS IS THE WHOLE SECURITY ARGUMENT ──
    --
    -- A collection must already exist with THIS organizer and THIS recipient.
    -- The vault comes off that row, so the only vaults reachable through this
    -- branch are ones this caller created through this same function. An id
    -- lifted from somebody else's page finds nothing and is refused with the
    -- same 42501 a typo gets.
    select c.recipient_vault_id into v_vault
      from public.collection c
     where c.organizer_person_id = v_organizer
       and c.recipient_person_id = p_recipient_person_id
     order by c.created_at
     limit 1;

    if v_vault is null then
      raise exception 'not a past recipient of the caller' using errcode = '42501';
    end if;

    v_recipient := p_recipient_person_id;

    -- p_recipient_name, p_recipient_locale: IGNORED, on purpose. The person row
    -- belongs to a third party who never authenticated and cannot object;
    -- renaming them from a form field is not something an organizer may do by
    -- accident. p_recipient_timezone is still used, but only for THIS
    -- collection's reveal — the recipient's own person.timezone is not written.
  end if;

  insert into public.collection (
    organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, deadline_at, reveal_local_date, reveal_local_time,
    reveal_timezone, surprise)
  values (
    v_organizer, v_recipient, v_vault,
    p_occasion,
    -- The deadline is derived in SQL from a LOCAL date in the recipient's zone
    -- for the same reason the reveal is (FEATURES.md §3): an instant sent from a
    -- browser bakes in whatever offset that browser believed, which is not the
    -- recipient's zone and is not necessarily right on the day.
    case when p_deadline_local_date is null then null
         else ((p_deadline_local_date + 1)::timestamp
                 at time zone p_recipient_timezone) - interval '1 microsecond' end,
    p_reveal_local_date, p_reveal_local_time, p_recipient_timezone, p_surprise)
  returning id into v_id;

  -- The link is minted on the next screen; the collection opens ready for it.
  update public.collection set state = 'collecting' where id = v_id;
  return v_id;
end;
$$;

comment on function public.create_collection(
  text, text, text, text, date, time, date, boolean, uuid) is
  'Creates a collection. p_recipient_person_id null mints a fresh person and '
  'vault (0005). Non-null is DOOR A (0013 §3): the collection lands in the '
  'vault that person already holds, verified inside the function against the '
  'caller''s own collection rows — 42501 otherwise. Zero rows move, and no '
  'person row belonging to a third party is written.';

-- ---------------------------------------------------------------------------
-- §4. app.join_authority — the resolve and the one-shot rule, once
--
-- claim_join_preview, claim_join and claim_join_bodies must agree about who may
-- join what, exactly and always. So they all call this, and none of them
-- re-implements a line of it.
--
-- The caller is identified by PERSON id rather than auth user id, because the
-- service_role path (§6) has no auth.uid() to read — it has the destination
-- vault, and therefore its owner. The rule is otherwise claim_vault's (0010 §6),
-- restated for a move rather than a bind:
--
--   42501  no such link, revoked, expired. One indistinguishable answer, so the
--          function is not an oracle.
--   AV003  this link is SPENT (claimed_at, by a claim or by an earlier join),
--          OR the person it names has EVER been adopted per the recovery_event
--          audit trail, OR that person is bound to an account that is not the
--          caller. "Ever", not "currently": person.auth_user_id is ON DELETE
--          SET NULL, so a deleted auth user leaves the row looking exactly as
--          it did before the first claim, and tests/06 TEST 25 is the proof
--          that memory has to live in the audit trail. A leaked link must not
--          become a way to help yourself to a vault somebody already holds.
--   already_yours  the link names a person row this very caller already is.
--          There is nothing to join; the vault is theirs already.
--
-- AV004 is deliberately absent. "The account already holds content" is the
-- PRECONDITION of Door B, not a refusal of it.
-- ---------------------------------------------------------------------------

create function app.join_authority(p_reveal_token text, p_me uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_link  public.recipient_link%rowtype;
  v_bound uuid;
begin
  -- Hashed in the first statement that touches it, and never mentioned again.
  select * into v_link
    from public.recipient_link l
   where l.token_hash = app.hash_secret(coalesce(p_reveal_token, ''));

  if v_link.id is null
     or v_link.revoked_at is not null
     or (v_link.expires_at is not null and v_link.expires_at <= clock_timestamp()) then
    raise exception 'link unavailable' using errcode = '42501';
  end if;

  if p_me is null then
    raise exception 'join(): no person row for the caller' using errcode = '42501';
  end if;

  if v_link.person_id = p_me then
    return jsonb_build_object('status', 'already_yours',
                              'link_id', v_link.id,
                              'collection_id', v_link.collection_id,
                              'person_id', v_link.person_id,
                              'from_vault_id', v_link.vault_id);
  end if;

  -- Spent, by a claim or by an earlier join. A second join on one link is
  -- refused here rather than discovered as "nothing to join" after the rows
  -- have already gone somewhere.
  if v_link.claimed_at is not null then
    raise exception 'link already used (person %)', v_link.person_id
      using errcode = 'AV003';
  end if;

  select p.auth_user_id into v_bound
    from public.person p where p.id = v_link.person_id;

  if v_bound is not null
     or exists (select 1 from public.recovery_event e
                 where e.person_id = v_link.person_id
                   and e.kind in ('claim_redeemed', 'code_redeemed')) then
    raise exception 'vault already claimed (person %)', v_link.person_id
      using errcode = 'AV003';
  end if;

  return jsonb_build_object('status', 'joinable',
                            'link_id', v_link.id,
                            'collection_id', v_link.collection_id,
                            'person_id', v_link.person_id,
                            'from_vault_id', v_link.vault_id);
end;
$$;

comment on function app.join_authority(text, uuid) is
  'Door B''s resolve plus the one-shot rule, written once (0013 §4). 42501 for '
  'no such / revoked / expired; AV003 for a spent link or a person who has ever '
  'been adopted; already_yours when the link names the caller. Never AV004.';

-- ---------------------------------------------------------------------------
-- §5. public.claim_join_preview — WHAT WOULD JOIN, and nothing else
--
-- No row moves, no claimed_at is written, no recovery_event is recorded, no
-- lock is taken. Calling it twice is the same as calling it once, and calling
-- it and then closing the tab leaves the link exactly as usable as it was —
-- which is the entire reason the product is allowed to ask the question.
--
-- STABLE, and that is the honest declaration rather than a convenience: 0008 §1
-- is the record of what happens when a read path takes a FOR UPDATE.
-- ---------------------------------------------------------------------------

create function public.claim_join_preview(p_reveal_token text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_me      uuid := app.current_person_id();
  v_auth    uuid := (select auth.uid());
  v_to      uuid;
  v_a       jsonb;
  v_coll    uuid;
  v_from    uuid;
  v_items   integer;
  v_sealed  integer;
begin
  if v_auth is null or v_me is null then
    raise exception 'claim_join_preview(): not signed in' using errcode = '42501';
  end if;

  select v.id into v_to from public.vault v where v.owner_person_id = v_me;
  if v_to is null then
    -- No vault of their own: there is nothing to join INTO, and claim_vault is
    -- the door they want. Answered as 42501 with every other "that does not
    -- work", so this function stays no kind of oracle.
    raise exception 'claim_join_preview(): the caller owns no vault'
      using errcode = '42501';
  end if;

  v_a := app.join_authority(p_reveal_token, v_me);
  if v_a ->> 'status' = 'already_yours' then
    return jsonb_build_object('ok', true, 'reason', 'already_yours');
  end if;

  v_coll := (v_a ->> 'collection_id')::uuid;
  v_from := (v_a ->> 'from_vault_id')::uuid;

  select count(*)::integer,
         count(*) filter (where i.body_sealed is not null)::integer
    into v_items, v_sealed
    from public.item i
   where i.collection_id = v_coll
     and i.vault_id = v_from;

  if v_items = 0 then
    return jsonb_build_object('ok', true, 'reason', 'nothing_to_join',
                              'collection_id', v_coll,
                              'from_vault_id', v_from,
                              'to_vault_id', v_to,
                              'item_count', 0, 'sealed_count', 0);
  end if;

  return jsonb_build_object(
    'ok', true, 'reason', 'joinable',
    'collection_id', v_coll,
    'from_vault_id', v_from,
    'to_vault_id', v_to,
    'item_count', v_items,
    'sealed_count', v_sealed);
end;
$$;

comment on function public.claim_join_preview(text) is
  'Door B''s read-only offer (0013 §5): what would move, from where, to where, '
  'and how many bodies would need resealing. Moves nothing, spends nothing, '
  'writes nothing. AV003/42501 exactly as claim_join does, so a preview is '
  'never shown for a link that cannot be used.';

-- ---------------------------------------------------------------------------
-- §6. public.claim_join_bodies — SERVICE ROLE ONLY
--
-- THE AMENDMENT, and it is not negotiable. This returns wrapped_dek, wrap_alg
-- and kms_key_id. In this stack `authenticated` is any holder of a user JWT,
-- including one held by a browser, so granting it there would put wrapped key
-- material one fetch away from client JavaScript — in a product whose entire
-- claim is that the server does not hand out what it cannot read. The web tier
-- is the only tier with the KMS unwrap path (web/src/lib/server/crypto/), and
-- that tier runs server-side where it can hold the service role.
--
-- Two further narrowings beyond the grant, because a grant is one line and this
-- is key material:
--
--   1. the role is checked INSIDE the function as well (belt and braces, the
--      same shape as resolve_recipient_link and media_commit);
--   2. ONLY SEALED ROWS COME BACK. The reseal needs nothing else, and a
--      plaintext body crossing this boundary would be a message leaving
--      Postgres for no reason at all. On the deployment as it stands that makes
--      this function return the empty set every time it is called.
--
-- p_to_vault_id is the destination, and it is what identifies the acting person
-- for the audit row. It NEVER comes from a form: it is the to_vault_id
-- claim_join_preview returned, and that function runs as the signed-in caller,
-- so it can only ever name the caller's own vault.
-- ---------------------------------------------------------------------------

create function public.claim_join_bodies(
  p_reveal_token text,
  p_to_vault_id  uuid)
returns table (
  item_id          uuid,
  body             jsonb,
  body_sealed      bytea,
  body_key_version integer,
  wrapped_dek      bytea,
  wrap_alg         text,
  kms_key_id       text,
  wrap_context     jsonb)
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_role text := coalesce(current_setting('role', true), 'none');
  v_me   uuid;
  v_a    jsonb;
  v_coll uuid;
  v_from uuid;
begin
  if v_role not in ('service_role', 'none') then
    raise exception 'claim_join_bodies() is the server''s: called as %', v_role
      using errcode = '42501';
  end if;

  select v.owner_person_id into v_me
    from public.vault v where v.id = p_to_vault_id;
  if v_me is null then
    raise exception 'claim_join_bodies(): no such destination vault'
      using errcode = '42501';
  end if;

  v_a := app.join_authority(p_reveal_token, v_me);
  if v_a ->> 'status' <> 'joinable' then
    -- already_yours has no bodies to reseal; there is nothing to move.
    return;
  end if;

  v_coll := (v_a ->> 'collection_id')::uuid;
  v_from := (v_a ->> 'from_vault_id')::uuid;

  return query
  with r as (
    select i.id as item_id, i.body, i.body_sealed, i.body_key_version,
           k.wrapped_dek, k.wrap_alg, k.kms_key_id, k.wrap_context
      from public.item i
      left join app.vault_key k
        on k.vault_id = i.vault_id
       and k.version  = i.body_key_version
       and k.state in ('active', 'retiring')
     where i.collection_id = v_coll
       and i.vault_id      = v_from
       -- Sealed rows only. See the header: a plaintext body has no AAD to
       -- invalidate, SQL moves it unaided, and it has no business here.
       and i.body_sealed is not null
     order by i.created_at, i.id
  ), a as (
    insert into app.key_access_audit (
      purpose, actor_person_id, vault_id, collection_id, item_count, key_versions)
    select 'join', v_me, v_from, v_coll,
           (select count(*) from r)::integer,
           coalesce((select array_agg(distinct r2.body_key_version)
                       from r r2 where r2.body_key_version is not null),
                    '{}'::integer[])
    returning 1
  )
  select r.item_id, r.body, r.body_sealed, r.body_key_version,
         r.wrapped_dek, r.wrap_alg, r.kms_key_id, r.wrap_context
    from r;
end;
$$;

comment on function public.claim_join_bodies(text, uuid) is
  'SERVICE ROLE ONLY (CLAIM-JOIN-CONTRACT.md amendment). The SEALED bodies of '
  'the collection a reveal link names, with the SOURCE vault''s key material '
  'beside each, so the web tier can reseal them for the destination vault. '
  'Never granted to authenticated: authenticated is any holder of a user JWT, '
  'a browser''s included. Audited into app.key_access_audit as purpose=join '
  'with the acting person on the row.';

-- ---------------------------------------------------------------------------
-- §7. public.claim_join — THE MOVE
--
-- One transaction. Re-verifies the link and the one-shot rule under a row lock,
-- refuses any sealed body it has not been handed a replacement ciphertext for,
-- moves the collection's vault-scoped rows, writes ONE manifest, spends the
-- link.
--
-- WHAT MOVES:
--   item          the collection's items, in the source vault.
--   item_media    their media references.
--   media_object  the objects those references point at, and ONLY those that
--                 nothing outside the move still references.
--   relationship  the rows for the people who wrote the moved items, so
--                 sync_people (0003) can still name them in the new vault. If
--                 the destination already has a row for that person the source
--                 row stays behind — and if the source row was BLOCKED, the
--                 destination row is forced to blocked. A block never weakens
--                 by moving (docs/review/BLOCK-IDENTITY-2026-09-11.md §5 rule 4).
--
-- WHAT DOES NOT: public.collection. See the header — moving it would hand an
-- organizer mintable claim authority over the joiner's own vault.
-- ---------------------------------------------------------------------------

create function public.claim_join(
  p_reveal_token text,
  p_resealed     jsonb default '[]'::jsonb)
returns jsonb
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_me      uuid := app.current_person_id();
  v_auth    uuid := (select auth.uid());
  v_to      uuid;
  v_a       jsonb;
  v_link    uuid;
  v_person  uuid;
  v_coll    uuid;
  v_from    uuid;
  v_active  integer;
  v_items   uuid[];
  v_sealed  integer;
  v_n       integer;
  v_media   uuid[];
  v_refs    uuid[];
  v_rels    uuid[];
  v_rel     public.relationship%rowtype;
  v_before  jsonb;
  v_manifest jsonb;
  v_event   uuid;
begin
  if v_auth is null or v_me is null then
    raise exception 'claim_join(): not signed in' using errcode = '42501';
  end if;

  select v.id into v_to from public.vault v where v.owner_person_id = v_me;
  if v_to is null then
    raise exception 'claim_join(): the caller owns no vault' using errcode = '42501';
  end if;

  -- The link row and the person row are locked for the rest of this
  -- transaction, so two joins racing on one link serialise and the second sees
  -- AV003 from app.join_authority rather than moving the same rows twice.
  perform 1 from public.recipient_link l
   where l.token_hash = app.hash_secret(coalesce(p_reveal_token, ''))
   for update;

  v_a := app.join_authority(p_reveal_token, v_me);
  if v_a ->> 'status' = 'already_yours' then
    return jsonb_build_object('ok', true, 'reason', 'already_yours');
  end if;

  v_link   := (v_a ->> 'link_id')::uuid;
  v_person := (v_a ->> 'person_id')::uuid;
  v_coll   := (v_a ->> 'collection_id')::uuid;
  v_from   := (v_a ->> 'from_vault_id')::uuid;

  perform 1 from public.person p where p.id = v_person for update;

  -- ── The rows in scope, locked, before anything is decided about them ──────
  -- Two statements, because FOR UPDATE may not be combined with an aggregate.
  perform 1 from public.item i
   where i.collection_id = v_coll and i.vault_id = v_from
   for update;

  select coalesce(array_agg(i.id order by i.created_at, i.id), '{}'::uuid[])
    into v_items
    from public.item i
   where i.collection_id = v_coll and i.vault_id = v_from;

  if cardinality(v_items) = 0 then
    -- Nothing to move, so nothing is spent. A link that would take no messages
    -- anywhere stays exactly as usable as it was.
    return jsonb_build_object('ok', true, 'reason', 'nothing_to_join',
                              'collection_id', v_coll,
                              'from_vault_id', v_from,
                              'to_vault_id', v_to,
                              'item_count', 0, 'sealed_count', 0);
  end if;

  select count(*)::integer into v_sealed
    from public.item i
   where i.id = any(v_items) and i.body_sealed is not null;

  -- THE MANIFEST'S ITEM LIST, TAKEN NOW — before anything is written, because
  -- key_version_before is exactly the thing the move is about to overwrite.
  -- Ids and integers; the ciphertext itself is never recorded here.
  select coalesce(jsonb_agg(jsonb_build_object(
           'item_id', i.id, 'key_version_before', i.body_key_version)
         order by i.created_at, i.id), '[]'::jsonb)
    into v_before
    from public.item i where i.id = any(v_items);

  -- ══════════════════════════════════════════════════════════════════════════
  --  THE RESEAL GUARD. Read the header before changing a line of this.
  --
  --  Envelope AAD binds (vault_id, item_id, key_version), so an UPDATE of
  --  vault_id on a sealed row does not migrate a message — it destroys it,
  --  silently, and the failure does not surface until somebody opens their
  --  mother's words on a birthday and gets an error.
  -- ══════════════════════════════════════════════════════════════════════════

  if jsonb_typeof(coalesce(p_resealed, '[]'::jsonb)) <> 'array' then
    raise exception 'claim_join(): p_resealed must be an array' using errcode = '22023';
  end if;

  -- An entry that names anything other than a SEALED item of THIS move is
  -- refused outright: the same statement that re-parents also writes
  -- body_sealed, so a stray entry is a write of arbitrary ciphertext into a row
  -- nobody asked about — including over a plaintext body.
  if exists (
    select 1 from jsonb_array_elements(coalesce(p_resealed, '[]'::jsonb)) e
     where not exists (
       select 1 from public.item i
        where i.id = (e ->> 'item_id')::uuid
          and i.id = any(v_items)
          and i.body_sealed is not null)) then
    raise exception
      'claim_join(): a resealed body names an item that is not a sealed item of this join'
      using errcode = '55006';
  end if;

  select count(distinct e ->> 'item_id')::integer into v_n
    from jsonb_array_elements(coalesce(p_resealed, '[]'::jsonb)) e;
  if v_n <> (select count(*)::integer
               from jsonb_array_elements(coalesce(p_resealed, '[]'::jsonb))) then
    raise exception 'claim_join(): p_resealed names an item twice'
      using errcode = '55006';
  end if;

  -- ABORT THE WHOLE JOIN. Never a half-move.
  if exists (
    select 1 from public.item i
     where i.id = any(v_items)
       and i.body_sealed is not null
       and not exists (
         select 1 from jsonb_array_elements(coalesce(p_resealed, '[]'::jsonb)) e
          where (e ->> 'item_id')::uuid = i.id)) then
    raise exception
      'claim_join(): refusing to move % sealed bodies with only % resealed — '
      'a partial move would destroy the remainder',
      v_sealed, v_n using errcode = '55006';
  end if;

  if v_sealed > 0 then
    select k.version into v_active
      from app.vault_key k where k.vault_id = v_to and k.state = 'active';
    if v_active is null then
      -- Exactly vault_key_apply_reseal's answer, and for exactly its reason.
      raise exception 'claim_join(): destination vault % has no active key', v_to
        using errcode = 'P0002';
    end if;
    if exists (
      select 1 from jsonb_array_elements(p_resealed) e
       where (e ->> 'key_version')::integer is distinct from v_active) then
      raise exception
        'claim_join(): refusing to write a version other than %, the destination''s active version',
        v_active using errcode = '55006';
    end if;
    if exists (
      select 1 from jsonb_array_elements(p_resealed) e
       where coalesce(octet_length((e ->> 'sealed')::bytea), 0) = 0) then
      raise exception 'claim_join(): a resealed body is empty' using errcode = '55006';
    end if;
  end if;

  -- ── The move. Every statement is an ordinary UPDATE, so app.touch() fires
  --    and each moved row takes a DESTINATION-vault stamp. That is what makes
  --    Android's ordinary delta pull deliver them with no client change.

  -- Relationships first, so the people exist in the vault before the messages
  -- they wrote arrive in it.
  v_rels := '{}'::uuid[];
  for v_rel in
    select r.*
      from public.relationship r
     where r.vault_id = v_from
       and r.person_id in (select distinct i.author_person_id
                             from public.item i
                            where i.id = any(v_items)
                              and i.author_person_id is not null)
     order by r.id
  loop
    if exists (select 1 from public.relationship d
                where d.vault_id = v_to and d.person_id = v_rel.person_id) then
      -- unique (vault_id, person_id): the source row cannot follow. It stays
      -- behind in the emptied vault, carrying nothing. But a BLOCK may never be
      -- weakened by a move, so it is carried across by hand.
      if v_rel.state = 'blocked' then
        update public.relationship d
           set state = 'blocked',
               blocked_at = coalesce(d.blocked_at, v_rel.blocked_at, clock_timestamp()),
               surfaceable_unprompted_default = false
         where d.vault_id = v_to and d.person_id = v_rel.person_id
           and d.state is distinct from 'blocked';
      end if;
    else
      update public.relationship r set vault_id = v_to where r.id = v_rel.id;
      v_rels := array_append(v_rels, v_rel.id);
    end if;
  end loop;

  -- Media objects, but only ones nothing outside this move still points at.
  select coalesce(array_agg(distinct m.id), '{}'::uuid[]) into v_media
    from public.media_object m
   where m.vault_id = v_from
     and exists (select 1 from public.item_media im
                  where im.media_id = m.id and im.item_id = any(v_items))
     and not exists (select 1 from public.item_media im
                      where im.media_id = m.id and not (im.item_id = any(v_items)));
  if cardinality(v_media) > 0 then
    update public.media_object m set vault_id = v_to where m.id = any(v_media);
  end if;

  -- The items. Plaintext rows are a plain re-parent; there is no AAD to
  -- invalidate.
  update public.item i set vault_id = v_to
   where i.id = any(v_items) and i.body_sealed is null;

  -- Sealed rows re-parent AND take their new ciphertext in the SAME statement,
  -- so there is no instant, not even inside this transaction, in which a row's
  -- vault_id and the AAD of its body disagree.
  if v_sealed > 0 then
    update public.item i
       set vault_id         = v_to,
           body_sealed      = r.sealed,
           body_key_version = r.key_version
      from (select (e ->> 'item_id')::uuid     as item_id,
                   (e ->> 'sealed')::bytea     as sealed,
                   (e ->> 'key_version')::integer as key_version
              from jsonb_array_elements(p_resealed) e) r
     where i.id = r.item_id and i.id = any(v_items);
  end if;

  -- The media references, after the items and the objects they name.
  select coalesce(array_agg(im.id), '{}'::uuid[]) into v_refs
    from public.item_media im
   where im.vault_id = v_from and im.item_id = any(v_items);
  if cardinality(v_refs) > 0 then
    update public.item_media im set vault_id = v_to where im.id = any(v_refs);
  end if;

  -- ── The manifest. This row is the undo. ──────────────────────────────────
  v_manifest := jsonb_build_object(
    'collection_id', v_coll,
    'from_vault_id', v_from,
    'to_vault_id', v_to,
    -- Captured before the move; see above.
    'items', v_before,
    'item_media', to_jsonb(v_refs),
    'media_objects', to_jsonb(v_media),
    'relationships', to_jsonb(v_rels),
    'sealed_count', v_sealed,
    'key_version_after', v_active);

  insert into public.recovery_event (
    person_id, kind, actor_auth_user_id, link_id,
    collection_id, from_vault_id, to_vault_id, manifest)
  values (v_person, 'collection_joined', v_auth, v_link,
          v_coll, v_from, v_to, v_manifest)
  returning id into v_event;

  update public.recipient_link set claimed_at = clock_timestamp() where id = v_link;

  return jsonb_build_object(
    'ok', true, 'reason', 'joined',
    'collection_id', v_coll,
    'from_vault_id', v_from,
    'to_vault_id', v_to,
    'item_count', cardinality(v_items),
    'sealed_count', v_sealed,
    'event_id', v_event);
end;
$$;

comment on function public.claim_join(text, jsonb) is
  'Door B''s consented move (0013 §7). One transaction: re-verify, refuse any '
  'sealed body without a resealed ciphertext under the destination''s ACTIVE '
  'key (55006), move the collection''s vault-scoped rows through ordinary '
  'UPDATEs so app.touch() stamps them for the destination vault, write one '
  'recovery_event manifest, spend the link. Never raises AV004.';

-- ---------------------------------------------------------------------------
-- §8. public.undo_collection_join — the way back
--
-- DECISIONS-2026-09-11.md §1: "The move is REVERSIBLE, with a manifest ... and
-- that undo is where 'nothing is lost' is actually at stake." So it is written
-- here, with the forward move, rather than left as a promise in a runbook.
--
-- service_role only. This is a support operation on two people's vaults at
-- once; there is no session in the product that may perform it, and there is no
-- UI that should offer it.
--
-- The same reseal rule applies in reverse, for the same reason: every sealed
-- body going home needs a ciphertext under the SOURCE vault's ACTIVE key.
-- ---------------------------------------------------------------------------

create function public.undo_collection_join(
  p_event_id uuid,
  p_resealed jsonb default '[]'::jsonb)
returns jsonb
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_role   text := coalesce(current_setting('role', true), 'none');
  v_e      public.recovery_event%rowtype;
  v_coll   uuid;
  v_from   uuid;
  v_to     uuid;
  v_items  uuid[];
  v_refs   uuid[];
  v_media  uuid[];
  v_rels   uuid[];
  v_sealed integer;
  v_active integer;
  v_n      integer;
begin
  if v_role not in ('service_role', 'none') then
    raise exception 'undo_collection_join() is an operator''s: called as %', v_role
      using errcode = '42501';
  end if;

  select * into v_e
    from public.recovery_event e
   where e.id = p_event_id and e.kind = 'collection_joined'
   for update;
  if v_e.id is null then
    raise exception 'undo_collection_join(): no such join event %', p_event_id
      using errcode = 'P0002';
  end if;

  if exists (select 1 from public.recovery_event u
              where u.kind = 'collection_join_undone'
                and u.manifest ->> 'undoes' = p_event_id::text) then
    return jsonb_build_object('ok', true, 'reason', 'already_undone',
                              'event_id', p_event_id);
  end if;

  v_coll := v_e.collection_id;
  -- Reversed on purpose: the rows go back to where the join took them from.
  v_from := v_e.to_vault_id;
  v_to   := v_e.from_vault_id;
  if v_coll is null or v_from is null or v_to is null then
    raise exception 'undo_collection_join(): event % has no manifest to reverse', p_event_id
      using errcode = '22023';
  end if;

  select coalesce(array_agg((x ->> 'item_id')::uuid), '{}'::uuid[]) into v_items
    from jsonb_array_elements(coalesce(v_e.manifest -> 'items', '[]'::jsonb)) x;
  select coalesce(array_agg(x::uuid), '{}'::uuid[]) into v_refs
    from jsonb_array_elements_text(coalesce(v_e.manifest -> 'item_media', '[]'::jsonb)) x;
  select coalesce(array_agg(x::uuid), '{}'::uuid[]) into v_media
    from jsonb_array_elements_text(coalesce(v_e.manifest -> 'media_objects', '[]'::jsonb)) x;
  select coalesce(array_agg(x::uuid), '{}'::uuid[]) into v_rels
    from jsonb_array_elements_text(coalesce(v_e.manifest -> 'relationships', '[]'::jsonb)) x;

  -- Only rows that are still where the join left them. Anything the owner has
  -- since deleted stays deleted: an undo restores a move, it does not resurrect.
  select count(*)::integer into v_sealed
    from public.item i
   where i.id = any(v_items) and i.vault_id = v_from and i.body_sealed is not null;

  if exists (
    select 1 from jsonb_array_elements(coalesce(p_resealed, '[]'::jsonb)) e
     where not exists (select 1 from public.item i
                        where i.id = (e ->> 'item_id')::uuid
                          and i.id = any(v_items)
                          and i.vault_id = v_from
                          and i.body_sealed is not null)) then
    raise exception 'undo_collection_join(): a resealed body is not part of this undo'
      using errcode = '55006';
  end if;

  if exists (
    select 1 from public.item i
     where i.id = any(v_items) and i.vault_id = v_from and i.body_sealed is not null
       and not exists (select 1 from jsonb_array_elements(coalesce(p_resealed, '[]'::jsonb)) e
                        where (e ->> 'item_id')::uuid = i.id)) then
    raise exception
      'undo_collection_join(): refusing a partial undo of % sealed bodies', v_sealed
      using errcode = '55006';
  end if;

  if v_sealed > 0 then
    select k.version into v_active
      from app.vault_key k where k.vault_id = v_to and k.state = 'active';
    if v_active is null then
      raise exception 'undo_collection_join(): vault % has no active key', v_to
        using errcode = 'P0002';
    end if;
    if exists (select 1 from jsonb_array_elements(p_resealed) e
                where (e ->> 'key_version')::integer is distinct from v_active) then
      raise exception
        'undo_collection_join(): refusing to write a version other than %', v_active
        using errcode = '55006';
    end if;
  end if;

  update public.relationship r set vault_id = v_to
   where r.id = any(v_rels) and r.vault_id = v_from;

  update public.media_object m set vault_id = v_to
   where m.id = any(v_media) and m.vault_id = v_from;

  update public.item i set vault_id = v_to
   where i.id = any(v_items) and i.vault_id = v_from and i.body_sealed is null;

  if v_sealed > 0 then
    update public.item i
       set vault_id = v_to, body_sealed = r.sealed, body_key_version = r.key_version
      from (select (e ->> 'item_id')::uuid        as item_id,
                   (e ->> 'sealed')::bytea        as sealed,
                   (e ->> 'key_version')::integer as key_version
              from jsonb_array_elements(p_resealed) e) r
     where i.id = r.item_id and i.vault_id = v_from;
  end if;

  update public.item_media im set vault_id = v_to
   where im.id = any(v_refs) and im.vault_id = v_from;

  select count(*)::integer into v_n
    from public.item i where i.id = any(v_items) and i.vault_id = v_to;

  -- The link becomes usable again: the join it was spent on did not happen.
  update public.recipient_link set claimed_at = null where id = v_e.link_id;

  insert into public.recovery_event (
    person_id, kind, actor_auth_user_id, link_id,
    collection_id, from_vault_id, to_vault_id, manifest)
  values (v_e.person_id, 'collection_join_undone', (select auth.uid()), v_e.link_id,
          v_coll, v_from, v_to,
          jsonb_build_object('undoes', p_event_id,
                             'items', to_jsonb(v_items),
                             'item_media', to_jsonb(v_refs),
                             'media_objects', to_jsonb(v_media),
                             'relationships', to_jsonb(v_rels)));

  return jsonb_build_object('ok', true, 'reason', 'undone',
                            'event_id', p_event_id,
                            'collection_id', v_coll,
                            'from_vault_id', v_from,
                            'to_vault_id', v_to,
                            -- How many of the manifest's items are actually
                            -- home, which is what an operator needs to see: a
                            -- row the owner deleted in between is not restored,
                            -- and the number says so.
                            'item_count', v_n,
                            'manifest_item_count', cardinality(v_items));
end;
$$;

comment on function public.undo_collection_join(uuid, jsonb) is
  'Reverses a collection_joined manifest (0013 §8). service_role only — it '
  'writes into two people''s vaults and no product session may do that. Same '
  'reseal rule in reverse: a sealed body goes home only with a ciphertext under '
  'the ORIGINAL vault''s active key. Restores the link so it is usable again.';

-- ---------------------------------------------------------------------------
-- §9. Privileges
--
-- Postgres grants EXECUTE to PUBLIC on every new function. 0005 §1 exists
-- because that default made the payment gate bypassable, so every function
-- above is revoked before it is granted, and tests/03 TEST 12 enforces the
-- class: no SECURITY DEFINER function in `public` outside the contributor
-- allowlist may be anon-executable.
--
-- claim_join_bodies and undo_collection_join are service_role ONLY. The first
-- is the contract's amendment (§6). The second writes into two vaults at once.
-- ---------------------------------------------------------------------------
do $$
declare fn text;
begin
  foreach fn in array array[
    'app.join_authority(text, uuid)',
    'public.my_past_recipients()',
    'public.create_collection(text, text, text, text, date, time, date, boolean, uuid)',
    'public.claim_join_preview(text)',
    'public.claim_join_bodies(text, uuid)',
    'public.claim_join(text, jsonb)',
    'public.undo_collection_join(uuid, jsonb)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated', fn);
    execute format('grant execute on function %s to service_role', fn);
  end loop;

  foreach fn in array array[
    'public.my_past_recipients()',
    'public.create_collection(text, text, text, text, date, time, date, boolean, uuid)',
    'public.claim_join_preview(text)',
    'public.claim_join(text, jsonb)'
  ] loop
    execute format('grant execute on function %s to authenticated', fn);
  end loop;
end $$;
