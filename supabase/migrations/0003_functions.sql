-- ============================================================================
-- 0003_functions.sql — the write paths that RLS cannot express on its own:
--   the unauthenticated contributor submit path, organizer moderation, the
--   author-revocation receipt, blocking, and the sync cursor.
--
-- VERIFICATION NOTE. Applied and exercised on a throwaway PostgreSQL 17.11
-- cluster: a full contributor submit, a duplicate-submit under max_submissions,
-- moderation, a receipt revocation and a cursor pull were all run end to end.
-- NOT verified: PostgREST's RPC surface (parameter naming, return shaping) and
-- behaviour under real GoTrue JWTs, because Docker is not running here.
--
-- Every SECURITY DEFINER function below sets search_path = '' and
-- schema-qualifies every reference. A definer function with a caller-controlled
-- search_path is a privilege-escalation primitive, not a style question.
--
-- NO MESSAGE CONTENT IN LOGS, EVER (TECH.md §6). No raise notice/warning in
-- this file interpolates body text, and every exception message below carries
-- ids and states only.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Opaque secrets
--
-- TECH.md §6: contributor links carry an opaque secret, not a JWT, and only its
-- hash is stored. Two gen_random_uuid() values give 256 bits from the same
-- CSPRNG the server already relies on, with no extension dependency.
-- ---------------------------------------------------------------------------

create function app.mint_secret()
returns text
language sql
volatile
set search_path = ''
as $$
  select replace(gen_random_uuid()::text, '-', '')
      || replace(gen_random_uuid()::text, '-', '')
$$;

create function app.hash_secret(p_secret text)
returns bytea
language sql
immutable
set search_path = ''
as $$
  select sha256(convert_to(p_secret, 'UTF8'))
$$;

comment on function app.hash_secret(text) is
  'sha256 of an opaque high-entropy secret. Not a password KDF on purpose: '
  'these are 256-bit random tokens, so there is nothing to brute-force and a '
  'slow hash would only add latency to every contributor page load.';

-- ---------------------------------------------------------------------------
-- 2. Collection links — mint, revoke
-- ---------------------------------------------------------------------------

-- Returns the secret exactly once. It is never stored, so it can never be shown
-- again; a lost link is re-minted, not recovered. Old links keep resolving
-- until they are explicitly revoked or expire (TECH.md §7.2).
create function public.create_collection_link(
  p_collection_id   uuid,
  p_expires_at      timestamptz default null,
  p_max_submissions integer default 200)
returns table (link_id uuid, secret text)
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_secret text;
begin
  if not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;

  v_secret := app.mint_secret();

  insert into public.collection_link
    (collection_id, token_hash, expires_at, max_submissions)
  values
    (p_collection_id, app.hash_secret(v_secret), p_expires_at, p_max_submissions)
  returning id into link_id;

  secret := v_secret;
  return next;
end;
$$;

create function public.revoke_collection_link(p_link_id uuid)
returns void
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_collection_id uuid;
begin
  select collection_id into v_collection_id
    from public.collection_link where id = p_link_id;
  if v_collection_id is null or not app.organizes_collection(v_collection_id) then
    raise exception 'not the organizer of link %', p_link_id using errcode = '42501';
  end if;
  update public.collection_link
     set revoked_at = coalesce(revoked_at, clock_timestamp())
   where id = p_link_id;
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. The contributor path — unauthenticated
-- ---------------------------------------------------------------------------

-- Resolve a link secret to a usable submission slot, or raise.
-- Takes the link row lock so max_submissions cannot be raced past.
create function app.resolve_link(p_secret text, p_consume boolean)
returns table (
  link_id            uuid,
  collection_id      uuid,
  recipient_vault_id uuid,
  recipient_person_id uuid,
  occasion           text,
  deadline_at        timestamptz,
  reveal_timezone    text)
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_link   public.collection_link%rowtype;
  v_coll   public.collection%rowtype;
  v_recent integer;
begin
  select * into v_link
    from public.collection_link l
   where l.token_hash = app.hash_secret(p_secret)
   for update;

  -- Deliberately one indistinguishable error for "no such link", "revoked" and
  -- "expired": a link is a capability, and distinguishing them turns the
  -- endpoint into an oracle for guessing them.
  if v_link.id is null
     or v_link.revoked_at is not null
     or (v_link.expires_at is not null and v_link.expires_at <= clock_timestamp())
     or (v_link.max_submissions is not null
         and v_link.submission_count >= v_link.max_submissions) then
    raise exception 'link unavailable' using errcode = '42501';
  end if;

  select * into v_coll from public.collection c where c.id = v_link.collection_id;
  if v_coll.state not in ('draft', 'collecting', 'moderating') then
    raise exception 'link unavailable' using errcode = '42501';
  end if;

  if p_consume then
    -- Burst control on an open "write anything to this person" link
    -- (TECH.md §6). The hard cap is max_submissions; this is the rate hook.
    select count(*) into v_recent
      from public.item i
     where i.submitted_via_link_id = v_link.id
       and i.created_at > clock_timestamp() - interval '1 minute';
    if v_recent >= 10 then
      raise exception 'too many submissions, try again shortly'
        using errcode = '53400';
    end if;

    update public.collection_link
       set submission_count = submission_count + 1
     where id = v_link.id;
  end if;

  link_id             := v_link.id;
  collection_id       := v_coll.id;
  recipient_vault_id  := v_coll.recipient_vault_id;
  recipient_person_id := v_coll.recipient_person_id;
  occasion            := v_coll.occasion;
  deadline_at         := v_coll.deadline_at;
  reveal_timezone     := v_coll.reveal_timezone;
  return next;
end;
$$;

-- "Open link → see who it's for" (STRATEGY.md §4). Returns the recipient's
-- display name and nothing else about the vault. Never any item, never a count
-- of who has written — DESIGN.md §13 forbids the counter, and it would also
-- leak the guest list.
create function public.collection_preview(p_secret text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_link   record;
  v_name   text;
  v_locale text;
begin
  select * into v_link from app.resolve_link(p_secret, false);
  select p.display_name, p.locale into v_name, v_locale
    from public.person p where p.id = v_link.recipient_person_id;

  return jsonb_build_object(
    'collection_id',    v_link.collection_id,
    'recipient_name',   v_name,
    'recipient_locale', v_locale,
    'occasion',         v_link.occasion,
    'deadline_at',      v_link.deadline_at,
    -- ANCHORS ONLY. PROMPTS.md §2 defines the contributor-facing set as exactly
    -- the five anchors plus "Something else", always last, never the default.
    -- The sentinels (self.*, import.*, direct.*) exist so that self-authored and
    -- imported items carry a prompt_id rather than a null (FEATURES.md §3.1);
    -- they are not choices, they are not translated, and handing them to a
    -- contributor would both render nonsense in the picker and poison the one
    -- measurement §3.1 calls the highest-leverage thing this product can learn.
    'prompts', (select jsonb_agg(jsonb_build_object('id', pr.id, 'category', pr.category)
                                 order by pr.ordinal)
                  from public.prompt pr
                 where pr.active and pr.category = 'anchor'));
end;
$$;

comment on function public.collection_preview(text) is
  'Anon. resolve_link is called with p_consume = false, so previewing a link '
  'never burns a submission slot.';

-- THE contributor submit path. anon executes this and nothing else.
--
-- The two body fields are separate parameters rather than a jsonb blob so the
-- two-field scaffold of PROMPTS.md §2 is structural: there is no way to submit
-- one undifferentiated paragraph. The specificity nudge (PROMPTS.md §4) is a
-- client concern and is deliberately NOT implemented here — it must never
-- block a submission, and a server-side check would be a block.
create function public.submit_contribution(
  p_secret               text,
  p_prompt_id            text,
  p_what_happened        text,
  p_why_it_mattered      text,
  p_author_display_name  text,
  p_author_timezone      text default null,
  p_body_lang            text default 'en',
  p_event_date           date default null,
  p_event_date_precision public.date_precision default 'unknown',
  p_author_person_id     uuid default null,
  p_media                jsonb default '[]'::jsonb)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_link    record;
  v_person  uuid;
  v_tz      text;
  v_item    uuid;
  v_receipt text;
  v_media   jsonb;
  v_media_id uuid;
  v_ord     integer := 0;
begin
  if length(btrim(coalesce(p_what_happened, ''))) = 0 then
    raise exception 'what_happened is required' using errcode = '22023';
  end if;
  if jsonb_array_length(coalesce(p_media, '[]'::jsonb)) > 1 then
    -- v1 collections are text plus one photo (STRATEGY.md §3, decision 7).
    raise exception 'at most one attachment' using errcode = '22023';
  end if;

  -- The prompt must be one the contributor was actually offered: an ACTIVE
  -- ANCHOR, the same set collection_preview() returns. A sentinel means
  -- "self-authored or imported" (FEATURES.md §3.1) and can never describe a
  -- collected item; accepting one here would silently mislabel the single
  -- measurement that tells us which prompts produce messages that land
  -- (PROMPTS.md §7). Checked BEFORE resolve_link consumes a submission slot,
  -- so a malformed client call never burns one.
  if not exists (select 1 from public.prompt p
                  where p.id = p_prompt_id and p.category = 'anchor' and p.active) then
    raise exception 'unknown anchor' using errcode = '22023';
  end if;

  select * into v_link from app.resolve_link(p_secret, true);

  -- A contributor may exist with no account for ever (FEATURES.md §3).
  v_tz := p_author_timezone;
  if not app.is_iana_timezone(v_tz) then
    v_tz := v_link.reveal_timezone;
  end if;

  if p_author_person_id is not null
     and exists (select 1 from public.person p where p.id = p_author_person_id) then
    v_person := p_author_person_id;
  else
    insert into public.person (display_name, timezone, locale)
    values (coalesce(nullif(btrim(p_author_display_name), ''), 'Someone'),
            v_tz,
            coalesce(nullif(p_body_lang, ''), 'en'))
    returning id into v_person;
  end if;

  -- So the recipient can archive, hide or block this contributor later
  -- (FEATURES.md §4.6). kind is 'contributor'; blocked is a STATE and is not
  -- reachable from here.
  insert into public.relationship (vault_id, person_id, kind)
  values (v_link.recipient_vault_id, v_person, 'contributor')
  on conflict (vault_id, person_id) do nothing;

  v_receipt := app.mint_secret();

  insert into public.item (
    vault_id, type, author_person_id, authored_by_owner, provenance,
    body, body_lang, collection_id, submitted_via_link_id,
    prompt_id, event_date, event_date_precision, receipt_token_hash)
  values (
    v_link.recipient_vault_id,
    'appreciation',
    v_person,
    false,                       -- STORED, and false: someone else wrote this
    'collected',
    jsonb_build_object('what_happened',   p_what_happened,
                       'why_it_mattered', coalesce(p_why_it_mattered, '')),
    coalesce(nullif(p_body_lang, ''), 'en'),
    v_link.collection_id,
    v_link.link_id,
    p_prompt_id,
    p_event_date,
    p_event_date_precision,
    app.hash_secret(v_receipt))
  returning id into v_item;
  -- t_item_defaults forces moderation_state = 'pending' and revealed_at = null
  -- here. A contributor cannot pre-approve or pre-reveal their own message.

  for v_media in select * from jsonb_array_elements(coalesce(p_media, '[]'::jsonb))
  loop
    insert into public.media_object (vault_id, r2_key, mime, byte_size, state)
    values (v_link.recipient_vault_id,
            v_media ->> 'r2_key',
            v_media ->> 'mime',
            nullif(v_media ->> 'byte_size', '')::bigint,
            'pending')
    returning id into v_media_id;

    insert into public.item_media (vault_id, item_id, media_id, ordinal)
    values (v_link.recipient_vault_id, v_item, v_media_id, v_ord);
    v_ord := v_ord + 1;
  end loop;

  -- The receipt secret is returned once and never stored (only its sha256 is).
  -- It is the entire mechanism behind consent_author_revocable — FEATURES.md
  -- §3.1's tenth correction — because the contributor has no account and no
  -- other way back in.
  return jsonb_build_object('item_id', v_item,
                            'receipt_secret', v_receipt);
end;
$$;

-- The other half of that mechanism. Anon, because the author never had an
-- account. Returns a plain false rather than raising when nothing matches, so
-- the endpoint is not a probe for valid receipts.
create function public.revoke_by_receipt(p_receipt_secret text)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_item public.item%rowtype;
begin
  select * into v_item
    from public.item i
   where i.receipt_token_hash = app.hash_secret(p_receipt_secret)
   for update;

  if v_item.id is null or not v_item.consent_author_revocable then
    return jsonb_build_object('revoked', false);
  end if;

  perform app.remove_item(v_item.id, 'author_revoked');
  return jsonb_build_object('revoked', true);
end;
$$;

-- ---------------------------------------------------------------------------
-- 4. Real removal (TECH.md §5.2)
--
-- Archive and hide are state changes on a live row and never come here. This is
-- only for removal that must propagate as a delete: a blocked contributor's
-- items, a rejected message, the owner's own deletion, legal erasure.
-- The tombstone carries no content — (id, vault_id, deleted_at, reason).
-- ---------------------------------------------------------------------------

create function app.remove_item(p_item_id uuid, p_reason public.tombstone_reason)
returns void
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_vault uuid;
begin
  select vault_id into v_vault from public.item where id = p_item_id;
  if v_vault is null then
    return;
  end if;

  insert into public.tombstone (vault_id, entity, entity_id, reason)
  values (v_vault, 'item', p_item_id, p_reason)
  on conflict (vault_id, entity, entity_id) do nothing;

  -- R2 grace period, so signed URLs already in flight do not 404 mid-read.
  update public.media_object m
     set purge_after = clock_timestamp() + interval '7 days',
         state = 'quarantined'
   where m.id in (select im.media_id from public.item_media im
                   where im.item_id = p_item_id)
     and not exists (select 1 from public.item_media im2
                      where im2.media_id = m.id and im2.item_id <> p_item_id);

  delete from public.item where id = p_item_id;
end;
$$;

create function public.delete_own_item(p_item_id uuid)
returns void
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_vault uuid;
begin
  select vault_id into v_vault from public.item where id = p_item_id;
  if v_vault is null or not app.owns_vault(v_vault) then
    raise exception 'not your item' using errcode = '42501';
  end if;
  perform app.remove_item(p_item_id, 'owner_deleted');
end;
$$;

-- FEATURES.md §4.6: "Recipient can block a contributor and remove their items."
-- Blocking is a relationship STATE, never a kind (§3.1).
create function public.block_contributor(
  p_vault_id     uuid,
  p_person_id    uuid,
  p_remove_items boolean default true)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_item_id uuid;
  v_removed integer := 0;
begin
  if not app.owns_vault(p_vault_id) then
    raise exception 'not your vault' using errcode = '42501';
  end if;

  insert into public.relationship (vault_id, person_id, kind, state, blocked_at,
                                   surfaceable_unprompted_default)
  values (p_vault_id, p_person_id, 'contributor', 'blocked', clock_timestamp(), false)
  on conflict (vault_id, person_id) do update
    set state = 'blocked',
        blocked_at = coalesce(relationship.blocked_at, clock_timestamp()),
        surfaceable_unprompted_default = false;

  if p_remove_items then
    for v_item_id in
      select i.id from public.item i
       where i.vault_id = p_vault_id and i.author_person_id = p_person_id
    loop
      perform app.remove_item(v_item_id, 'blocked_contributor');
      v_removed := v_removed + 1;
    end loop;
  end if;

  return jsonb_build_object('blocked', true, 'items_removed', v_removed);
end;
$$;

-- ---------------------------------------------------------------------------
-- 5. Organizer moderation (FEATURES.md §4.6 — every message, before reveal)
-- ---------------------------------------------------------------------------

create function public.moderate_item(
  p_item_id uuid,
  p_state   public.moderation_state)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_item public.item%rowtype;
begin
  select * into v_item from public.item where id = p_item_id;
  if v_item.id is null or v_item.collection_id is null
     or not app.organizes_collection(v_item.collection_id) then
    raise exception 'not the organizer of item %', p_item_id using errcode = '42501';
  end if;

  if p_state = 'rejected' and v_item.revealed_at is not null then
    -- Already in the recipient's hands: a rejection now is a real removal, so
    -- it must leave a tombstone rather than only flipping a column.
    perform app.remove_item(p_item_id, 'moderation_rejected');
    return jsonb_build_object('item_id', p_item_id, 'moderation_state', 'rejected',
                              'removed', true);
  end if;

  -- Guarded transition, not an action: replaying it is a no-op that succeeds.
  update public.item
     set moderation_state = p_state
   where id = p_item_id
     and moderation_state is distinct from p_state;

  return jsonb_build_object('item_id', p_item_id, 'moderation_state', p_state,
                            'removed', false);
end;
$$;

-- Collection state is not in the UPDATE grant, because 'scheduled' has a
-- payment precondition and 'revealed' belongs to the clock. Those two go
-- through 0004; everything else goes through here.
create function public.set_collection_state(
  p_collection_id uuid,
  p_state         public.collection_state)
returns public.collection_state
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_from public.collection_state;
begin
  if not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;
  if p_state in ('scheduled', 'revealed') then
    raise exception 'use public.schedule_reveal(); % is not organizer-writable',
      p_state using errcode = '42501';
  end if;

  select state into v_from from public.collection where id = p_collection_id;

  if not (
       (v_from = 'draft'      and p_state in ('collecting', 'cancelled'))
    or (v_from = 'collecting' and p_state in ('moderating', 'cancelled'))
    or (v_from = 'moderating' and p_state in ('collecting', 'cancelled'))
    -- An organizer may still cancel after scheduling. app.execute_reveal()
    -- treats a cancelled collection as a successful no-op, so the already
    -- enqueued reveal job needs no separate cleanup.
    or (v_from = 'scheduled'  and p_state = 'cancelled')
    or (v_from = p_state)
  ) then
    raise exception 'illegal collection transition % -> %', v_from, p_state
      using errcode = '22023';
  end if;

  update public.collection set state = p_state
   where id = p_collection_id and state is distinct from p_state;
  return p_state;
end;
$$;

-- ---------------------------------------------------------------------------
-- 6. Sync (TECH.md §5)
-- ---------------------------------------------------------------------------

-- SECURITY INVOKER on purpose: RLS is the enforcement, so this function cannot
-- become a way around it, and the column-level SELECT grants of 0002 shape the
-- payload (receipt_token_hash is not in the item projection because it is not
-- in the grant).
--
-- The cursor is the TUPLE (updated_at, id), strictly greater — that is the
-- whole point of the commit-ordered stamp in TECH.md §5.1.
--
-- The stream NEVER filters on a mutable predicate (§5.2 cause 1). Archived,
-- hidden and rejected rows all flow; filtering happens only in the client's
-- read queries. Tombstones flow through the 'tombstone' entity.
create function public.sync_pull(
  p_vault_id         uuid,
  p_entity           text,
  p_after_updated_at timestamptz default '-infinity'::timestamptz,
  p_after_id         uuid default '00000000-0000-0000-0000-000000000000'::uuid,
  p_limit            integer default 500)
returns setof jsonb
language plpgsql
stable
as $$
declare
  v_table text;
  v_cols  text;
  v_vcol  text := 'vault_id';
begin
  case p_entity
    when 'item' then
      v_table := 'public.item';
      -- explicit projection: to_jsonb(t) would require SELECT on every column,
      -- and receipt_token_hash is granted to nobody.
      v_cols := 'id, vault_id, type, author_person_id, authored_by_owner, provenance,'
             || 'body, body_sealed, body_key_version, body_lang, collection_id,'
             || 'submitted_via_link_id, prompt_id, prompt_version, created_at,'
             || 'event_date, event_date_precision, visibility, moderation_state,'
             || 'revealed_at, consent_surfaceable_unprompted, consent_printable,'
             || 'consent_author_revocable, updated_at';
    when 'media_object'    then v_table := 'public.media_object';    v_cols := '*';
    when 'item_media'      then v_table := 'public.item_media';      v_cols := '*';
    when 'relationship'    then v_table := 'public.relationship';    v_cols := '*';
    when 'surfacing_rule'  then v_table := 'public.surfacing_rule';  v_cols := '*';
    when 'surfacing_weight' then v_table := 'public.surfacing_weight'; v_cols := '*';
    when 'surfacing_event' then v_table := 'public.surfacing_event';  v_cols := '*';
    when 'tombstone'       then v_table := 'public.tombstone';       v_cols := '*';
    when 'collection'      then v_table := 'public.collection';      v_cols := '*';
                                v_vcol  := 'recipient_vault_id';
    else
      raise exception 'unknown sync entity %', p_entity using errcode = '22023';
  end case;

  return query execute format(
    'select to_jsonb(x) from (select %s from %s t
       where t.%I = $1 and (t.updated_at, t.id) > ($2, $3)
       order by t.updated_at, t.id limit $4) x',
    v_cols, v_table, v_vcol)
  using p_vault_id, p_after_updated_at, p_after_id, least(greatest(p_limit, 1), 2000);
end;
$$;

-- person is not vault-scoped and so carries no commit-ordered stamp. It is a
-- small full-refresh set rather than a cursor stream; a person edit re-stamps
-- the relationship rows that reference them (t_person_restamp in 0001), which
-- is the client's signal to call this.
create function public.sync_people(p_vault_id uuid)
returns setof jsonb
language sql
stable
as $$
  select to_jsonb(x)
    from (select p.id, p.display_name, p.timezone, p.locale, p.created_at, p.updated_at
            from public.person p
           where p.id in (select r.person_id from public.relationship r
                           where r.vault_id = p_vault_id)
              or p.id in (select v.owner_person_id from public.vault v
                           where v.id = p_vault_id)) x
$$;

create function public.sync_state(p_vault_id uuid)
returns jsonb
language sql
stable
as $$
  select jsonb_build_object(
           'vault_id',      v.id,
           'sync_epoch',    v.sync_epoch,
           'purged_before', v.purged_before,
           'change_clock',  v.change_clock,
           'server_time',   clock_timestamp())
    from public.vault v where v.id = p_vault_id
$$;

comment on function public.sync_state(uuid) is
  'A client whose cursor is older than purged_before, or whose sync_epoch no '
  'longer matches, must full-resync.';

-- TECH.md §5.2 cause 2: push FIELD-DELTAS, never whole rows. A device offline
-- for a week pushing a whole row would revert a hide made elsewhere. Only keys
-- actually present in p_fields are written, and only these five keys exist —
-- moderation_state and revealed_at are not among them and are not in the
-- UPDATE grant either.
-- SECURITY INVOKER, so RLS and the column grants both still apply.
create function public.push_item_fields(p_item_id uuid, p_fields jsonb)
returns void
language sql
volatile
as $$
  update public.item set
    visibility = case when p_fields ? 'visibility'
                      then (p_fields ->> 'visibility')::public.item_visibility
                      else visibility end,
    consent_surfaceable_unprompted =
      case when p_fields ? 'consent_surfaceable_unprompted'
           then (p_fields ->> 'consent_surfaceable_unprompted')::boolean
           else consent_surfaceable_unprompted end,
    consent_printable =
      case when p_fields ? 'consent_printable'
           then (p_fields ->> 'consent_printable')::boolean
           else consent_printable end,
    event_date = case when p_fields ? 'event_date'
                      then (p_fields ->> 'event_date')::date
                      else event_date end,
    event_date_precision =
      case when p_fields ? 'event_date_precision'
           then (p_fields ->> 'event_date_precision')::public.date_precision
           else event_date_precision end
  where id = p_item_id;
$$;

-- FEATURES.md §4.3: full export, any time, no account needed to keep it.
-- SECURITY INVOKER, so it exports exactly what the caller may read.
create function public.export_vault(p_vault_id uuid)
returns jsonb
language sql
stable
as $$
  select jsonb_build_object(
    'exported_at',   clock_timestamp(),
    'vault',         (select to_jsonb(v) from public.vault v where v.id = p_vault_id),
    'people',        coalesce((select jsonb_agg(x) from public.sync_people(p_vault_id) x), '[]'::jsonb),
    'items',         coalesce((select jsonb_agg(x) from public.sync_pull(p_vault_id, 'item', '-infinity', '00000000-0000-0000-0000-000000000000', 2000) x), '[]'::jsonb),
    'media',         coalesce((select jsonb_agg(x) from public.sync_pull(p_vault_id, 'media_object', '-infinity', '00000000-0000-0000-0000-000000000000', 2000) x), '[]'::jsonb),
    'item_media',    coalesce((select jsonb_agg(x) from public.sync_pull(p_vault_id, 'item_media', '-infinity', '00000000-0000-0000-0000-000000000000', 2000) x), '[]'::jsonb),
    'relationships', coalesce((select jsonb_agg(x) from public.sync_pull(p_vault_id, 'relationship', '-infinity', '00000000-0000-0000-0000-000000000000', 2000) x), '[]'::jsonb))
$$;

-- ---------------------------------------------------------------------------
-- 7. EXECUTE privileges
--
-- Start from zero, then hand out exactly three functions to anon. Those three
-- are the complete unauthenticated surface of this database.
-- ---------------------------------------------------------------------------

revoke all on all functions in schema public from public, anon, authenticated;

grant execute on function public.collection_preview(text)                      to anon, authenticated;
grant execute on function public.submit_contribution(
  text, text, text, text, text, text, text, date, public.date_precision, uuid, jsonb)
                                                                               to anon, authenticated;
grant execute on function public.revoke_by_receipt(text)                       to anon, authenticated;

grant execute on function public.create_collection_link(uuid, timestamptz, integer) to authenticated;
grant execute on function public.revoke_collection_link(uuid)                  to authenticated;
grant execute on function public.moderate_item(uuid, public.moderation_state)  to authenticated;
grant execute on function public.set_collection_state(uuid, public.collection_state) to authenticated;
grant execute on function public.block_contributor(uuid, uuid, boolean)        to authenticated;
grant execute on function public.delete_own_item(uuid)                         to authenticated;
grant execute on function public.sync_pull(uuid, text, timestamptz, uuid, integer) to authenticated;
grant execute on function public.sync_people(uuid)                             to authenticated;
grant execute on function public.sync_state(uuid)                              to authenticated;
grant execute on function public.push_item_fields(uuid, jsonb)                 to authenticated;
grant execute on function public.export_vault(uuid)                            to authenticated;

grant execute on all functions in schema public to service_role;
