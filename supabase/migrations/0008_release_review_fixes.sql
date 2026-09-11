-- ============================================================================
-- 0008_release_review_fixes.sql — root-cause fixes from the adversarial release
-- review. Every item here was confirmed by executing it, not by reading it;
-- the regression tests are supabase/tests/04_contributor_surface.sql and
-- supabase/tests/05_authority_and_sync.sql.
--
--   §1  collection_preview raised 25006 for EVERY contributor link load
--   §2  submit_contribution accepted a caller-chosen author person id
--   §3  organizer authority never ended at the reveal (FEATURES.md §4.6)
--   §4  any authenticated account could INSERT a collection into any vault
--   §5  push_item_fields ignored observed_at (TECH.md §5.2 cause 2)
--   §6  media_object rows were never promoted out of 'pending' (and the
--       first cut of the fix refused its only caller, the service_role web)
--   §7  the pg_cron poller of 0004 §6, now verified on the local stack
--
-- Conventions are those of 0003: every SECURITY DEFINER function sets
-- search_path = '' and schema-qualifies every reference; no exception message
-- carries message content, only ids, states and stamps (TECH.md §6).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1. The contributor link load. [PILOT BLOCKER]
--
-- public.collection_preview is STABLE — correctly: it reads, and PostgREST
-- serves a STABLE RPC over GET inside a READ ONLY transaction. But it called
-- app.resolve_link(), whose first statement was `SELECT ... FOR UPDATE` on the
-- link row, unconditionally. FOR UPDATE is a write-lock and is refused in a
-- read-only transaction, so every link load — valid links included — raised
-- SQLSTATE 25006 and the web rendered its outage page. Reproduced against the
-- local stack with both GET and POST before this migration:
--   {"code":"25006","message":"cannot execute SELECT FOR UPDATE in a read-only transaction"}
-- No contribution could enter the system.
--
-- The lock exists so max_submissions cannot be raced past on SUBMIT. A preview
-- consumes nothing, so it has nothing to protect: the read path is split so the
-- row lock is taken only when p_consume is true. collection_preview stays
-- STABLE, which is the honest declaration and what lets PostgREST cache and
-- GET it. Making it VOLATILE would also have "worked", by lying about a read.
-- ---------------------------------------------------------------------------

create or replace function app.resolve_link(p_secret text, p_consume boolean)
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
  if p_consume then
    -- The submit path: the row lock is what makes submission_count and
    -- max_submissions race-free, and it is held to commit.
    select * into v_link
      from public.collection_link l
     where l.token_hash = app.hash_secret(p_secret)
       for update;
  else
    -- The preview path: a plain read, so it is legal in the READ ONLY
    -- transaction PostgREST runs a STABLE function in. The worst a lock-free
    -- preview can do is show "open" to a contributor whose submit then finds
    -- the last slot taken — and submit re-checks under the lock.
    select * into v_link
      from public.collection_link l
     where l.token_hash = app.hash_secret(p_secret);
  end if;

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

comment on function app.resolve_link(text, boolean) is
  'p_consume = true takes the link row lock and counts a submission; '
  'p_consume = false is a pure read and MUST stay one, because '
  'public.collection_preview is STABLE and PostgREST runs it READ ONLY (0008 §1).';

comment on function public.collection_preview(text) is
  'Anon. STABLE on purpose: PostgREST serves it over GET in a READ ONLY '
  'transaction, so nothing it reaches may lock or write. resolve_link is called '
  'with p_consume = false, which is the lock-free read path (0008 §1), so '
  'previewing a link never burns a submission slot. Regression: tests/04.';

-- ---------------------------------------------------------------------------
-- §2. The author is always minted fresh. [RELEASE]
--
-- submit_contribution took p_author_person_id and, on nothing more than an
-- existence check, attributed the new message to that person. Person ids are
-- readable by anyone who ever organized a collection for the recipient
-- (person_select via app.person_visible), and this is the ANON path. So a past
-- organizer holding any open link could plant a message "from" the recipient's
-- dead parent — the one failure IDEA.md §6 says the product can never survive.
-- No caller ever set the parameter. It is removed from the signature rather
-- than ignored, so the old call shape fails loudly (42883) instead of quietly
-- discarding an argument a future client might rely on.
--
-- While the function is being redefined: it now also returns the media_object
-- ids it created, so the web can call public.media_commit (§6) on them without
-- a second lookup. Keys are only added; 'item_id' and 'receipt_secret' are
-- unchanged.
-- ---------------------------------------------------------------------------

drop function public.submit_contribution(
  text, text, text, text, text, text, text, date, public.date_precision, uuid, jsonb);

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
  p_media                jsonb default '[]'::jsonb)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_link     record;
  v_person   uuid;
  v_tz       text;
  v_item     uuid;
  v_receipt  text;
  v_media    jsonb;
  v_media_id uuid;
  v_ord      integer := 0;
  v_media_out jsonb := '[]'::jsonb;
begin
  if length(btrim(coalesce(p_what_happened, ''))) = 0 then
    raise exception 'what_happened is required' using errcode = '22023';
  end if;
  if jsonb_array_length(coalesce(p_media, '[]'::jsonb)) > 1 then
    -- v1 collections are text plus one photo (STRATEGY.md §3, decision 7).
    raise exception 'at most one attachment' using errcode = '22023';
  end if;

  -- The prompt must be one the contributor was actually offered: an ACTIVE
  -- ANCHOR, the same set collection_preview() returns. Checked BEFORE
  -- resolve_link consumes a submission slot, so a malformed call never burns one.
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

  -- ALWAYS a new person. An unauthenticated caller can name themselves; they
  -- can never claim to BE an existing person (0008 §2). De-duplicating repeat
  -- contributors is a recipient-side, post-reveal concern, never an anon input.
  insert into public.person (display_name, timezone, locale)
  values (coalesce(nullif(btrim(p_author_display_name), ''), 'Someone'),
          v_tz,
          coalesce(nullif(p_body_lang, ''), 'en'))
  returning id into v_person;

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

    v_media_out := v_media_out || jsonb_build_object(
      'media_id', v_media_id, 'r2_key', v_media ->> 'r2_key', 'ordinal', v_ord);
    v_ord := v_ord + 1;
  end loop;

  -- The receipt secret is returned once and never stored (only its sha256 is).
  -- It is the entire mechanism behind consent_author_revocable. It is NOT a
  -- credential for media_commit (§6): the upload is committed by the server,
  -- with the hash the server computed, and the media ids returned here are
  -- what the web hands to that call.
  return jsonb_build_object('item_id', v_item,
                            'receipt_secret', v_receipt,
                            'media', v_media_out);
end;
$$;

revoke all on function public.submit_contribution(
  text, text, text, text, text, text, text, date, public.date_precision, jsonb)
  from public;
grant execute on function public.submit_contribution(
  text, text, text, text, text, text, text, date, public.date_precision, jsonb)
  to anon, authenticated, service_role;

-- ---------------------------------------------------------------------------
-- §3. Organizer authority ends at the reveal. [RELEASE]
--
-- FEATURES.md §4.6: "Organizer moderates every message BEFORE reveal." Once an
-- item is in the recipient's hands it is the recipient's — theirs to archive,
-- hide, delete or export, and nobody else's. Two paths ignored that:
--
--   * item_select_organizer had no reveal condition, so an ex-organizer could
--     read every body in a collection they once ran, for ever.
--   * moderate_item routed 'rejected' on an already-revealed item to
--     app.remove_item — a hard delete, with tombstone, out of the recipient's
--     vault, years later, by someone who may by then be estranged.
--
-- Both are gated on the ITEM's revealed_at, not the collection's state, and
-- that distinction is what keeps TECH.md §7.1 rule 4 intact: a message still
-- pending after the birthday has revealed_at IS NULL, so the organizer can
-- still see it and still approve it, and t_item_reveal_late_approval delivers
-- it. Only what has already reached the recipient is out of reach.
--
-- A replay of the state an item already holds (approve an approved, revealed
-- item — a retried request) changes nothing, so it succeeds as a no-op, the
-- same idempotency every other transition in this schema has (§7.1 rule 1).
-- Any actual change on a revealed item is refused with 42501.
-- ---------------------------------------------------------------------------

drop policy item_select_organizer on public.item;

create policy item_select_organizer on public.item
  for select to authenticated
  using (collection_id is not null
         and revealed_at is null
         and app.organizes_collection(collection_id));

comment on policy item_select_organizer on public.item is
  'The organizer reads items awaiting moderation and nothing else: once '
  'revealed_at is set the message belongs to the recipient (FEATURES.md 4.6, '
  '0008 §3).';

create or replace function public.moderate_item(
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

  if v_item.revealed_at is not null then
    if v_item.moderation_state = p_state then
      -- A retried request. Nothing would change; report that nothing did.
      return jsonb_build_object('item_id', p_item_id, 'moderation_state', p_state,
                                'removed', false, 'replayed', true);
    end if;
    -- Moderation is BEFORE reveal (FEATURES.md §4.6). A revealed message is the
    -- recipient's; removal from here on is theirs alone (delete_own_item,
    -- block_contributor) or the author's own receipt.
    raise exception 'item % was revealed at %; moderation is closed',
      p_item_id, v_item.revealed_at using errcode = '42501';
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

-- The third organizer read path, 0006's audited decrypt for the moderation
-- queue. It verified organizer-ship and then returned every item in the
-- collection, revealed ones included — the same hole as the policy above, one
-- layer down (the web server calls it as service_role on the organizer's
-- behalf). Same gate, same reason. Body otherwise unchanged from 0006.
create or replace function public.open_for_moderation(
  p_actor_person_id uuid,
  p_collection_id   uuid,
  p_limit           integer default 500)
returns table (
  item_id          uuid,
  vault_id         uuid,
  body             jsonb,
  body_sealed      bytea,
  body_key_version integer,
  moderation_state public.moderation_state,
  created_at       timestamptz,
  wrapped_dek      bytea,
  wrap_alg         text,
  kms_key_id       text,
  wrap_context     jsonb)
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_vault uuid;
begin
  select c.recipient_vault_id into v_vault
    from public.collection c
   where c.id = p_collection_id
     and c.organizer_person_id = p_actor_person_id;
  if v_vault is null then
    raise exception
      'open_for_moderation(): person % does not organize collection %',
      p_actor_person_id, p_collection_id using errcode = '42501';
  end if;

  return query
  with r as (
    select i.id as item_id, i.vault_id, i.body, i.body_sealed,
           i.body_key_version, i.moderation_state, i.created_at,
           k.wrapped_dek, k.wrap_alg, k.kms_key_id, k.wrap_context
      from public.item i
      left join app.vault_key k
        on k.vault_id = i.vault_id
       and k.version  = i.body_key_version
       and k.state in ('active', 'retiring')
     where i.collection_id = p_collection_id
       and i.revealed_at is null           -- 0008 §3: before reveal, only
     order by i.created_at, i.id
     limit least(greatest(coalesce(p_limit, 500), 1), 2000)
  ), a as (
    insert into app.key_access_audit (
      purpose, actor_person_id, vault_id, collection_id, item_count, key_versions)
    select 'moderation', p_actor_person_id, v_vault, p_collection_id,
           (select count(*) from r)::integer,
           coalesce((select array_agg(distinct r2.body_key_version)
                       from r r2 where r2.body_key_version is not null),
                    '{}'::integer[])
    returning 1
  )
  select r.item_id, r.vault_id, r.body, r.body_sealed, r.body_key_version,
         r.moderation_state, r.created_at,
         r.wrapped_dek, r.wrap_alg, r.kms_key_id, r.wrap_context
    from r;
end;
$$;

-- ---------------------------------------------------------------------------
-- §4. No direct INSERT on collection. [RELEASE]
--
-- collection_insert_organizer only established that the inserter was the
-- organizer; it said nothing about the recipient. Combined with the column
-- grant, any authenticated account could open a collection — and therefore
-- mint links, and therefore an unbounded stream of item + relationship writes —
-- into ANY vault whose (vault id, owner person id) pair it knew. A past
-- organizer knows exactly that pair for every recipient they ever had, and
-- blocking them (a relationship state on the recipient's side) does nothing
-- to a brand-new collection. The product never used this path: create_collection
-- (0005) mints its own person and vault. Policy and grant are both removed.
-- t_collection_recipient_owns_vault (0001) still guards the privileged paths.
-- ---------------------------------------------------------------------------

drop policy collection_insert_organizer on public.collection;
revoke insert on public.collection from authenticated;

-- ---------------------------------------------------------------------------
-- §5. Field-delta push must carry what the client observed. [RELEASE]
--
-- TECH.md §5.2 cause 2 is "whole-row last-writer-wins on push", and the defence
-- is field-deltas. push_item_fields already took field-deltas — but applied
-- them blind. A device offline for a week, holding a coalesced 'normal' for
-- visibility, pushed it on reconnect and reverted a hide the owner made
-- elsewhere the day before, on the very same field. Field granularity does not
-- help when the field itself is the one that changed.
--
-- The client now states which version of the row its delta was made against:
-- p_observed_at is the row's updated_at as the client last pulled it. If the
-- row has moved on, the push is refused with SQLSTATE AV001 and the client
-- classifies it STALE — drop the op, let the next pull deliver the truth. The
-- compare is at row granularity because the row carries one commit-ordered
-- stamp (§5.1); a false STALE (some OTHER field moved) costs one pull, a
-- missed one costs a hidden message resurfacing. That asymmetry decides it.
--
-- The new stamp is returned so the same device can push again without a pull.
-- It must be carried verbatim: stamps are microsecond-precise and a client
-- that rounds one to the millisecond will be STALE against its own write,
-- for ever. (shared/sync/ServerStamp is that carrier.)
--
-- p_observed_at has no default and the two-argument form is dropped: a caller
-- that omits it must fail at the call, not silently keep the old behaviour.
-- SECURITY INVOKER as before, so RLS and the column grants both still apply.
-- ---------------------------------------------------------------------------

drop function public.push_item_fields(uuid, jsonb);

create function public.push_item_fields(
  p_item_id     uuid,
  p_fields      jsonb,
  p_observed_at timestamptz)
returns jsonb
language plpgsql
volatile
as $$
declare
  v_current timestamptz;
  v_new     timestamptz;
begin
  if p_observed_at is null then
    raise exception 'p_observed_at is required: the updated_at the client last pulled'
      using errcode = '22023';
  end if;
  if p_fields is null or jsonb_typeof(p_fields) <> 'object' then
    raise exception 'p_fields must be an object of field deltas' using errcode = '22023';
  end if;

  -- Under RLS an item the caller may not update is indistinguishable from one
  -- that no longer exists, and both mean the same to the outbox: drop the op.
  select i.updated_at into v_current from public.item i where i.id = p_item_id;
  if not found then
    raise exception 'item % is not visible to the caller', p_item_id
      using errcode = 'P0002';
  end if;

  if v_current > p_observed_at then
    raise exception 'stale push: item % is at %, client observed %',
      p_item_id, v_current, p_observed_at
      using errcode = 'AV001';
  end if;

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
  where id = p_item_id
    and updated_at = v_current          -- the same guard, re-checked under the row write
  returning updated_at into v_new;

  if v_new is null then
    raise exception 'stale push: item % moved while the delta was applied', p_item_id
      using errcode = 'AV001';
  end if;

  return jsonb_build_object('item_id', p_item_id, 'updated_at', v_new);
end;
$$;

comment on function public.push_item_fields(uuid, jsonb, timestamptz) is
  'Field-delta push (TECH.md 5.2). Refuses with SQLSTATE AV001 (client: STALE) '
  'when the row''s updated_at is newer than p_observed_at; P0002 when the row '
  'is not visible to the caller (client: NOT_FOUND). Returns the new updated_at, '
  'which the client must carry verbatim as its next observed_at.';

revoke all on function public.push_item_fields(uuid, jsonb, timestamptz) from public;
grant execute on function public.push_item_fields(uuid, jsonb, timestamptz)
  to authenticated, service_role;

-- ---------------------------------------------------------------------------
-- §6. Committing an upload: pending → uploaded.
--
-- submit_contribution inserts media_object rows as 'pending' and nothing in the
-- schema ever promoted one. media_uploaded_has_bytes requires a content hash
-- for 'uploaded', and the contributor path has no place to produce one at
-- submit time: the bytes went straight to R2. This is that place.
--
-- ONE caller: the web server, as service_role, after it has read the object
-- back from R2 and computed the sha256 itself (web/src/lib/server/media/
-- commit.ts, docs/RELEASE.md). That is the invariant the hash exists for — "a
-- hash the SERVER computed, never one the uploader asserted" — and it decides
-- who may call this: nobody who could have asserted a hash. Not the
-- contributor's browser (it holds the receipt secret, and a receipt-based
-- variant of this function let it mark its own photo 'uploaded' with any hash,
-- or with no bytes in R2 at all), and not the vault owner from their phone.
-- The first cut of this migration had exactly that receipt/owner contract and
-- was unusable by its only caller: service_role has auth.uid() = null and no
-- receipt, so every production call was refused and every contributed photo
-- stayed 'pending' — invisible in the reveal (reveal/source.ts renders only
-- 'uploaded'), silently, which is the IDEA.md §6 class of failure.
--
-- The signature is the one the web already calls, by name, with nothing else:
--   public.media_commit(p_media_id, p_content_hash, p_byte_size)
-- Authority is the EXECUTE grant (service_role only, as 0007 does for the
-- worker surface) and, belt and braces, the transaction role: PostgREST runs
-- every request under SET LOCAL ROLE, which SECURITY DEFINER does not hide
-- (current_setting('role') survives the user-id switch), so a stray future
-- grant to anon or authenticated still gets 42501 here. A session that never
-- SET ROLE at all ('none': the seed, psql, pg_cron) is a superuser and trusted.
--
-- "Only if the facts match": the row is the record of what the server agreed
-- to (submit_contribution wrote r2_key, mime and byte_size from the signed
-- descriptor). A commit whose byte_size disagrees with the row, or whose hash
-- disagrees with one already recorded, is refused with AV002 and changes
-- nothing. A replay with matching facts is a no-op that succeeds. A
-- quarantined object (its item was removed) can never be resurrected. An
-- unknown id is P0002 — the caller is the server, so the answer can be plain.
-- ---------------------------------------------------------------------------

create function public.media_commit(
  p_media_id     uuid,
  p_content_hash bytea,
  p_byte_size    bigint)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_media public.media_object%rowtype;
  v_role  text := coalesce(current_setting('role', true), 'none');
begin
  if v_role not in ('service_role', 'none') then
    raise exception 'media_commit() is the server''s: called as %', v_role
      using errcode = '42501';
  end if;

  if p_content_hash is null or octet_length(p_content_hash) <> 32 then
    raise exception 'content_hash must be a 32-byte sha256' using errcode = '22023';
  end if;
  if p_byte_size is null or p_byte_size <= 0 then
    raise exception 'byte_size must be positive' using errcode = '22023';
  end if;

  select * into v_media from public.media_object m where m.id = p_media_id for update;
  if v_media.id is null then
    raise exception 'no media_object %', p_media_id using errcode = 'P0002';
  end if;

  if v_media.state = 'quarantined' then
    raise exception 'media % is quarantined', v_media.id using errcode = '42501';
  end if;

  if v_media.byte_size is not null and v_media.byte_size <> p_byte_size then
    raise exception 'media % byte_size mismatch: row %, commit %',
      v_media.id, v_media.byte_size, p_byte_size using errcode = 'AV002';
  end if;
  if v_media.content_hash is not null and v_media.content_hash <> p_content_hash then
    raise exception 'media % content_hash mismatch', v_media.id using errcode = 'AV002';
  end if;

  if v_media.state = 'uploaded' then
    -- Facts matched above; a retried commit is a no-op that succeeds.
    return jsonb_build_object('media_id', v_media.id, 'state', 'uploaded',
                              'replayed', true);
  end if;

  update public.media_object
     set state        = 'uploaded',
         content_hash = p_content_hash,
         byte_size    = p_byte_size
   where id = v_media.id;

  return jsonb_build_object('media_id', v_media.id, 'state', 'uploaded',
                            'replayed', false);
end;
$$;

comment on function public.media_commit(uuid, bytea, bigint) is
  'Promotes a media_object from pending to uploaded once the web server has '
  'the bytes in R2 and has computed their sha256 itself. service_role only: '
  'EXECUTE grant plus a transaction-role check, because the hash must never '
  'come from anyone who could have asserted it (0008 §6). AV002 on a '
  'byte_size/content_hash disagreement with the row; 42501 quarantined or '
  'wrong caller; P0002 unknown id; a replay with matching facts is a no-op.';

revoke all on function public.media_commit(uuid, bytea, bigint) from public;
grant execute on function public.media_commit(uuid, bytea, bigint) to service_role;

-- ---------------------------------------------------------------------------
-- §7. pg_cron — now verified, and kept.
--
-- 0004 §6 registered `appreciation-vault-tick` (`* * * * *`, app.tick) inside a
-- guard its author could only watch take the exception path. On the local
-- Supabase stack pg_cron 1.6.4 is preloaded with cron.database_name = postgres,
-- the extension creates, the job registers as `postgres`, and it runs:
-- tests/05 asserts a succeeded row in cron.job_run_details and a 'scheduler'
-- heartbeat written by a tick nobody in the suite called. It stays, as the
-- second poller for the pilot (TECH.md §7.0 gotcha 1): app.claim_jobs is FOR
-- UPDATE SKIP LOCKED and every job is a guarded transition, so two pollers
-- cannot double-fire and cannot double-claim.
--
-- One consequence worth knowing: the 'scheduler' heartbeat now reports that
-- SOME poller is alive, not that the external worker is. That is the right
-- signal for the reveal, which either poller fires; the worker's own liveness
-- for the job types only it can run (notify.*, email) needs its own heartbeat
-- name, which is the worker's to record.
--
-- pg_cron keeps a row per run in cron.job_run_details — half a million a year
-- at one tick a minute — so a weekly prune is registered under the same guard.
-- ---------------------------------------------------------------------------

do $$
begin
  begin
    perform cron.schedule(
      'appreciation-vault-cron-prune', '17 3 * * 0',
      $cron$delete from cron.job_run_details where end_time < now() - interval '14 days'$cron$);
    raise notice 'pg_cron scheduled: appreciation-vault-cron-prune';
  exception when others then
    raise notice 'pg_cron not available (%); no run-detail prune registered', sqlstate;
  end;
end;
$$;


-- ── 8. scheduler_health must count 'failed' jobs ────────────────────────────
--
-- A job that exhausts max_attempts lands in state 'failed', where the 0007
-- health payload did not count it. The worker's /health/reveal now treats a
-- missing failed count as "degraded" and answers 503 — correctly, because a
-- health check that cannot see failures is not a health check. This adds the
-- field. CREATE OR REPLACE preserves the service_role-only ACL from 0007; it is
-- restated anyway so a reader does not have to trust that.
create or replace function public.scheduler_health()
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select jsonb_build_object(
    'last_heartbeat_at', (select max(last_ok_at) from app.heartbeat),
    'due_now',           (select count(*) from app.scheduled_jobs
                           where state = 'pending' and run_at <= now()),
    'overdue',           (select count(*) from app.scheduled_jobs
                           where state = 'pending' and run_at < now() - interval '3 minutes'),
    'held_for_human',    (select count(*) from app.scheduled_jobs
                           where state = 'needs_attention'),
    'claimed',           (select count(*) from app.scheduled_jobs where state = 'claimed'),
    'failed',            (select count(*) from app.scheduled_jobs where state = 'failed')
  );
$$;
revoke execute on function public.scheduler_health() from public, anon, authenticated;
grant  execute on function public.scheduler_health() to service_role;
