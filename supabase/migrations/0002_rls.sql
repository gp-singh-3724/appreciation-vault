-- ============================================================================
-- 0002_rls.sql — row-level security, and the column-level GRANTs that RLS
--                cannot express (TECH.md §6: "RLS for tenant isolation,
--                enforced at the database, not in application code")
--
-- VERIFICATION NOTE. Applied end to end to a throwaway PostgreSQL 17.11 cluster
-- with the anon/authenticated/service_role roles and a minimal auth.uid() shim,
-- and the isolation properties below were exercised with SET ROLE. NOT verified:
-- behaviour against the real GoTrue JWT claims, and PostgREST's own view of
-- these grants. Docker is not running here, so the Supabase stack never started.
--
-- Two mechanisms, deliberately both:
--
--   RLS is ROW-granular.  It answers "which rows may this role touch."
--   GRANT is COLUMN-granular. It answers "which columns may this role write."
--
-- The second is what makes FEATURES.md §3.1's three-actor correction real. The
-- owner holds UPDATE on item.visibility and nothing else; moderation_state
-- belongs to the organizer (via an RPC) and revealed_at belongs to the clock
-- (via the reveal job). A policy alone could not express that, and a single
-- enum column could not either — which is exactly the bug §3.1 corrects.
--
-- Contributors are UNAUTHENTICATED (TECH.md §8). See §4 below for the anon
-- posture: anon holds no privilege on any content table at all, and reaches
-- public.item only through the SECURITY DEFINER submit path in 0003.
-- ============================================================================

-- Supabase provides these roles. Created here only so that these migrations
-- also apply to a bare Postgres (CI without the Supabase stack).
do $$
begin
  if not exists (select 1 from pg_catalog.pg_roles where rolname = 'anon') then
    create role anon nologin noinherit;
  end if;
  if not exists (select 1 from pg_catalog.pg_roles where rolname = 'authenticated') then
    create role authenticated nologin noinherit;
  end if;
  if not exists (select 1 from pg_catalog.pg_roles where rolname = 'service_role') then
    create role service_role nologin noinherit bypassrls;
  end if;
end;
$$;

-- ---------------------------------------------------------------------------
-- 1. Policy helpers
--
-- SECURITY DEFINER, because a policy on public.vault that itself selects from
-- public.vault recurses. The definer runs as the table owner, which is not
-- subject to those policies, so the recursion is broken at the one place it
-- would otherwise occur.
--
-- search_path = '' on every one of them: a SECURITY DEFINER function with a
-- caller-controlled search_path is a privilege-escalation primitive.
--
-- (select auth.uid()) rather than auth.uid(): the subquery form is an
-- InitPlan, so the planner evaluates it once per statement and hoists it out of
-- the per-row filter. Written inline it is re-evaluated for every candidate row.
--
-- STABLE, so the result is cached within the statement.
-- ---------------------------------------------------------------------------

create function app.current_person_id()
returns uuid
language sql
stable
security definer
set search_path = ''
as $$
  select p.id
    from public.person p
   where p.auth_user_id = (select auth.uid())
$$;

create function app.owns_vault(p_vault_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
      from public.vault v
      join public.person p on p.id = v.owner_person_id
     where v.id = p_vault_id
       and p.auth_user_id = (select auth.uid())
  )
$$;

create function app.organizes_collection(p_collection_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
      from public.collection c
      join public.person p on p.id = c.organizer_person_id
     where c.id = p_collection_id
       and p.auth_user_id = (select auth.uid())
  )
$$;

-- A person is visible to the caller if it is the caller, if they contribute to
-- a vault the caller owns, or if they are a party to a collection the caller
-- organizes. Nothing else — the person table is not a directory.
create function app.person_visible(p_person_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select p_person_id = app.current_person_id()
     or exists (
          select 1
            from public.relationship r
            join public.vault v  on v.id = r.vault_id
            join public.person o on o.id = v.owner_person_id
           where r.person_id = p_person_id
             and o.auth_user_id = (select auth.uid())
        )
     or exists (
          select 1
            from public.collection c
            join public.person o on o.id = c.organizer_person_id
           where o.auth_user_id = (select auth.uid())
             and p_person_id in (c.recipient_person_id, c.organizer_person_id)
        )
$$;

-- ---------------------------------------------------------------------------
-- 2. Enable RLS everywhere
--
-- NOT "force": app.stamp(), the submit path and the reveal job are SECURITY
-- DEFINER functions owned by the table owner, and FORCE would subject them to
-- these policies too — which would break the stamp allocator that every write
-- in the schema depends on. Owner-bypass is the intended Supabase posture; the
-- owner role is never a role any client can assume.
-- ---------------------------------------------------------------------------

alter table public.person          enable row level security;
alter table public.vault           enable row level security;
alter table public.prompt          enable row level security;
alter table public.collection      enable row level security;
alter table public.collection_link enable row level security;
alter table public.item            enable row level security;
alter table public.media_object    enable row level security;
alter table public.item_media      enable row level security;
alter table public.relationship    enable row level security;
alter table public.surfacing_rule  enable row level security;
alter table public.surfacing_weight enable row level security;
alter table public.surfacing_event enable row level security;
alter table public.tombstone       enable row level security;

-- ---------------------------------------------------------------------------
-- 3. Policies — authenticated
-- ---------------------------------------------------------------------------

-- person -------------------------------------------------------------------
create policy person_select on public.person
  for select to authenticated
  using (app.person_visible(id));

create policy person_insert_self on public.person
  for insert to authenticated
  with check (auth_user_id = (select auth.uid()));

create policy person_update_self on public.person
  for update to authenticated
  using (auth_user_id = (select auth.uid()))
  with check (auth_user_id = (select auth.uid()));

-- vault --------------------------------------------------------------------
-- "Vault owners read only their own vault." There is no cross-vault read of
-- any kind for any authenticated role.
create policy vault_select_owner on public.vault
  for select to authenticated
  using (app.owns_vault(id));

create policy vault_insert_owner on public.vault
  for insert to authenticated
  with check (owner_person_id = app.current_person_id());

create policy vault_update_owner on public.vault
  for update to authenticated
  using (app.owns_vault(id))
  with check (app.owns_vault(id));

-- prompt -------------------------------------------------------------------
-- Reference ids only, no copy. The contributor web app needs them before any
-- authentication exists, so anon reads it too.
create policy prompt_select on public.prompt
  for select to anon, authenticated
  using (true);

-- collection ---------------------------------------------------------------
create policy collection_select_organizer on public.collection
  for select to authenticated
  using (app.organizes_collection(id));

-- A surprise collection is invisible to its recipient until it has been
-- revealed. STRATEGY.md §3 decision 8: surprise by default.
create policy collection_select_recipient on public.collection
  for select to authenticated
  using (app.owns_vault(recipient_vault_id)
         and (surprise is false or state = 'revealed'));

-- This policy establishes only that the inserting user is the organizer. The
-- other half of the isolation — that recipient_vault_id is the vault owned by
-- recipient_person_id, so a collection cannot deliver contributions into a
-- third party's vault — is t_collection_recipient_owns_vault in 0001. It is a
-- trigger rather than a WITH CHECK clause because the predicate has to look at
-- another table, and because service_role and the seed path must satisfy it
-- too; a policy would exempt both.
create policy collection_insert_organizer on public.collection
  for insert to authenticated
  with check (organizer_person_id = app.current_person_id());

create policy collection_update_organizer on public.collection
  for update to authenticated
  using (app.organizes_collection(id))
  with check (app.organizes_collection(id));

-- collection_link ----------------------------------------------------------
-- Row access for the organizer; token_hash is withheld by GRANT, not by policy
-- (§4). Minting and revoking go through 0003.
create policy collection_link_select_organizer on public.collection_link
  for select to authenticated
  using (app.organizes_collection(collection_id));

-- item ---------------------------------------------------------------------
-- The owner sees revealed items only. This is not a "filter on a mutable
-- predicate" in the sense TECH.md §5.2 forbids — unrevealed content must not
-- leave the server at all, and when revealed_at flips, app.stamp() re-stamps
-- the row, so it enters the delta at that moment and no row is ever skipped.
-- visibility and moderation_state are NEVER filtered here: archived and hidden
-- rows must keep flowing (§5.2 cause 1) or a device that missed the change
-- never learns of it.
create policy item_select_owner on public.item
  for select to authenticated
  using (app.owns_vault(vault_id) and revealed_at is not null);

-- The organizer must read pending items to moderate them (FEATURES.md §4.6),
-- and only within collections they organize.
create policy item_select_organizer on public.item
  for select to authenticated
  using (collection_id is not null and app.organizes_collection(collection_id));

-- "Add your own" (FEATURES.md §5): four types, one flow. Never into a
-- collection — collection_id is not in the INSERT grant, so an owner-authored
-- item can never be smuggled into someone's moderation queue.
create policy item_insert_owner on public.item
  for insert to authenticated
  with check (app.owns_vault(vault_id)
              and collection_id is null
              and provenance in ('self', 'imported'));

create policy item_update_owner on public.item
  for update to authenticated
  using (app.owns_vault(vault_id) and revealed_at is not null)
  with check (app.owns_vault(vault_id));

-- No DELETE policy for anyone. Real removal writes a tombstone first and goes
-- through 0003 (TECH.md §5.2); a bare delete would lose the row from every
-- offline client silently.

-- media_object / item_media -------------------------------------------------
create policy media_object_select_owner on public.media_object
  for select to authenticated using (app.owns_vault(vault_id));
create policy media_object_insert_owner on public.media_object
  for insert to authenticated with check (app.owns_vault(vault_id));
create policy media_object_update_owner on public.media_object
  for update to authenticated
  using (app.owns_vault(vault_id)) with check (app.owns_vault(vault_id));

create policy item_media_select_owner on public.item_media
  for select to authenticated using (app.owns_vault(vault_id));
create policy item_media_insert_owner on public.item_media
  for insert to authenticated with check (app.owns_vault(vault_id));

-- relationship --------------------------------------------------------------
create policy relationship_select_owner on public.relationship
  for select to authenticated using (app.owns_vault(vault_id));
create policy relationship_insert_owner on public.relationship
  for insert to authenticated with check (app.owns_vault(vault_id));
-- Note: blocked_at is not in the UPDATE grant and the table's check constraint
-- requires it whenever state = 'blocked'. Blocking therefore cannot happen by a
-- direct write; it must go through public.block_contributor() in 0003, which
-- also tombstones the blocked person's items. Archiving and deceased-marking
-- are ordinary writes and stay direct.
create policy relationship_update_owner on public.relationship
  for update to authenticated
  using (app.owns_vault(vault_id)) with check (app.owns_vault(vault_id));

-- surfacing -----------------------------------------------------------------
create policy surfacing_rule_all_owner on public.surfacing_rule
  for all to authenticated
  using (app.owns_vault(vault_id)) with check (app.owns_vault(vault_id));

create policy surfacing_weight_all_owner on public.surfacing_weight
  for all to authenticated
  using (app.owns_vault(vault_id)) with check (app.owns_vault(vault_id));

create policy surfacing_event_select_owner on public.surfacing_event
  for select to authenticated using (app.owns_vault(vault_id));
create policy surfacing_event_insert_owner on public.surfacing_event
  for insert to authenticated with check (app.owns_vault(vault_id));

-- tombstone -----------------------------------------------------------------
create policy tombstone_select_owner on public.tombstone
  for select to authenticated using (app.owns_vault(vault_id));

-- ---------------------------------------------------------------------------
-- 4. anon — the contributor
--
-- THERE IS NO SELECT POLICY FOR anon ON public.item, AND THERE NEVER MAY BE.
-- The item table is write-only from a contributor's position: they may put a
-- message in and they may revoke their own by receipt, and they may read
-- nothing. A single anon SELECT policy here would expose every message in every
-- vault to anyone holding any collection link.
--
-- anon holds no privilege at all on item, person, vault, collection,
-- collection_link, media_object, item_media, relationship, surfacing_* or
-- tombstone (see the REVOKE in §5). The submit path is
-- public.submit_contribution() in 0003 — one SECURITY DEFINER function with
-- search_path = '' that validates the opaque link secret, enforces expiry,
-- revocation and max_submissions under the link's row lock, and inserts exactly
-- one item that is forced to moderation_state='pending' and revealed_at=null by
-- t_item_defaults.
--
-- Routing the write through a definer function rather than an anon INSERT
-- policy is deliberate. An RLS policy cannot take the link secret as a
-- parameter, so an anon INSERT policy would have to trust a session GUC set
-- earlier in the same transaction — a value the client also controls, and one
-- that cannot be made single-use because WITH CHECK runs after BEFORE triggers.
-- The function has no such gap: the secret is verified and the submission
-- counted in the same statement that inserts the row.
--
-- The only privileges anon receives anywhere are EXECUTE on three functions
-- (0003): collection_preview, submit_contribution, revoke_by_receipt.
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- 5. GRANTs — the column-granular half
-- ---------------------------------------------------------------------------

grant usage on schema public to anon, authenticated, service_role;

-- Policy helpers are evaluated with the privileges of the QUERYING role, so
-- authenticated needs to be able to call them. Nothing else in schema app is
-- callable: app.stamp(), app.touch() and the whole of 0004 stay private.
grant usage on schema app to anon, authenticated;
revoke all on all functions in schema app from public, anon, authenticated;
alter default privileges in schema app revoke execute on functions from public;
grant execute on function app.current_person_id()          to authenticated;
grant execute on function app.owns_vault(uuid)             to authenticated;
grant execute on function app.organizes_collection(uuid)   to authenticated;
grant execute on function app.person_visible(uuid)         to authenticated;

-- Start from zero. Supabase's cloud default is to expose new tables in `public`
-- to the Data API roles; config.toml sets auto_expose_new_tables = false, and
-- this revoke makes the migration correct regardless of that setting.
revoke all on all tables    in schema public from anon, authenticated;
revoke all on all sequences in schema public from anon, authenticated;
revoke all on all functions in schema public from public, anon, authenticated;
alter default privileges in schema public revoke execute on functions from public;

-- person: name/timezone/locale are the owner's to change. auth_user_id is
-- writable only at insert (account linking) and never afterwards.
grant select (id, display_name, timezone, locale, created_at, updated_at)
  on public.person to authenticated;
grant insert (id, auth_user_id, display_name, timezone, locale) on public.person to authenticated;
grant update (display_name, timezone, locale) on public.person to authenticated;

-- vault: surfacing_prefs is the owner's. change_clock, sync_epoch and
-- purged_before are server-owned — a client that could write change_clock could
-- rewind the sync cursor for the whole vault.
grant select on public.vault to authenticated;
grant insert (id, owner_person_id, surfacing_prefs) on public.vault to authenticated;
grant update (surfacing_prefs) on public.vault to authenticated;

grant select on public.prompt to anon, authenticated;

-- collection: the reveal INTENT is the organizer's to set. reveal_at is derived
-- and never writable. state is not writable either: draft→collecting→
-- moderating→scheduled→revealed goes through public.set_collection_state() and
-- public.schedule_reveal(), because 'scheduled' has a payment precondition and
-- 'revealed' belongs to the clock. Payment columns are RPC-only.
grant select on public.collection to authenticated;
grant insert (id, organizer_person_id, recipient_person_id, recipient_vault_id,
              occasion, deadline_at, reveal_local_date, reveal_local_time,
              reveal_timezone, surprise)
  on public.collection to authenticated;
grant update (occasion, deadline_at, reveal_local_date, reveal_local_time,
              reveal_timezone, surprise)
  on public.collection to authenticated;

-- collection_link: token_hash is excluded from the SELECT grant. The organizer
-- may list and inspect their links; nobody may read the hash back through the
-- Data API, and the secret was never stored to begin with.
grant select (id, collection_id, expires_at, revoked_at, max_submissions,
              submission_count, created_at, updated_at)
  on public.collection_link to authenticated;

-- item: THE three-actor correction, enforced by GRANT.
--   owner    → visibility, consent_*            (below)
--   organizer→ moderation_state                 (public.moderate_item, 0003)
--   clock    → revealed_at                      (app.execute_reveal, 0004)
-- receipt_token_hash appears in no grant at all: it is the contributor's
-- revocation credential and no other party has any business reading it.
-- updated_at appears in no INSERT or UPDATE grant: only app.stamp() may write
-- a cursor stamp, or a client could forge one and strand itself.
grant select (id, vault_id, type, author_person_id, authored_by_owner, provenance,
              body, body_sealed, body_key_version, body_lang, collection_id,
              submitted_via_link_id, prompt_id, prompt_version, created_at,
              event_date, event_date_precision, visibility, moderation_state,
              revealed_at, consent_surfaceable_unprompted, consent_printable,
              consent_author_revocable, updated_at)
  on public.item to authenticated;
grant insert (id, vault_id, type, author_person_id, authored_by_owner, provenance,
              body, body_sealed, body_key_version, body_lang, prompt_id,
              prompt_version, event_date, event_date_precision,
              consent_surfaceable_unprompted, consent_printable,
              consent_author_revocable)
  on public.item to authenticated;
grant update (visibility, consent_surfaceable_unprompted, consent_printable,
              event_date, event_date_precision)
  on public.item to authenticated;

grant select on public.media_object to authenticated;
grant insert (id, vault_id, r2_key, content_hash, byte_size, mime,
              width_px, height_px, duration_ms, state)
  on public.media_object to authenticated;
grant update (state, content_hash, byte_size, mime, width_px, height_px, duration_ms)
  on public.media_object to authenticated;

grant select on public.item_media to authenticated;
grant insert (id, vault_id, item_id, media_id, ordinal) on public.item_media to authenticated;

grant select on public.relationship to authenticated;
grant insert (id, vault_id, person_id, kind, surfaceable_unprompted_default)
  on public.relationship to authenticated;
grant update (kind, state, permissions, surfaceable_unprompted_default)
  on public.relationship to authenticated;

grant select, delete on public.surfacing_rule to authenticated;
grant insert (id, vault_id, channel, enabled, filter, quiet_hours_start,
              quiet_hours_end, blackout_dates)
  on public.surfacing_rule to authenticated;
grant update (enabled, filter, quiet_hours_start, quiet_hours_end, blackout_dates)
  on public.surfacing_rule to authenticated;

grant select, delete on public.surfacing_weight to authenticated;
grant insert (id, vault_id, rule_id, authored_by_owner, type, weight)
  on public.surfacing_weight to authenticated;
grant update (weight) on public.surfacing_weight to authenticated;

grant select on public.surfacing_event to authenticated;
grant insert (id, vault_id, item_id, channel, outcome, occurred_at, client_event_id)
  on public.surfacing_event to authenticated;

grant select on public.tombstone to authenticated;

-- service_role is BYPASSRLS in Supabase and is the worker's identity.
grant all on all tables in schema public to service_role;
grant usage on schema app to service_role;
