-- ============================================================================
-- 0006 — envelope encryption: the key table, the two rotations, and the three
--        audited decrypt paths.
--
-- TECH.md §6: "per-vault data key, wrapped by a KMS key. Item bodies and media
-- encrypted at rest with it." §6.2 names the three server-side flows that still
-- need an audited decrypt and says all three are required, so this is "a cost to
-- accept, not avoid". This migration is the accounting for that cost.
--
-- ── What is NOT here, and why ───────────────────────────────────────────────
--
-- No AES-GCM in SQL. pgcrypto ships CBC and ECB block modes and PGP CFB; it has
-- no AEAD, so there is no way to authenticate additional data inside Postgres.
-- AAD is not a nicety here — it is the whole of §3 of this design (it turns a
-- row-swap into a decrypt failure), so the seal and open operations live in the
-- application, in TypeScript, over WebCrypto. See worker/src/crypto/.
--
-- Postgres therefore holds three things and no more:
--   1. the WRAPPED data key, versioned, never the plaintext key;
--   2. the state machine for the two rotations;
--   3. the audit trail for the three privileged decrypt paths.
--
-- ── What "reachable only by service_role and SECURITY DEFINER functions" means
--
-- app.vault_key lives in schema `app`, which config.toml deliberately keeps off
-- the Data API (`schemas = ["public", "graphql_public"]`). So the table is not
-- addressable by PostgREST at all — no policy has to hold the line, because
-- there is no route to the table for a browser to take.
--
-- RLS is enabled and FORCED on it anyway, with zero policies, which makes the
-- default deny explicit and survives someone later adding `app` to the exposed
-- schemas. But be honest about what that buys: service_role is BYPASSRLS in
-- Supabase, so for service_role the boundary is the absent GRANT, not the RLS.
-- The rule that keeps this true is the last section of this file: every new
-- table here is revoked from every role, including service_role, and the only
-- way in is a SECURITY DEFINER function that writes an audit row on the way.
--
-- ── The limit of the audit ──────────────────────────────────────────────────
--
-- A holder of the service key can call vault_key_material() with purpose 'read'
-- and select public.item directly, and the audit will not name it. The audit is
-- not a capability boundary against a compromised service key; it is a record of
-- the application's own privileged flows, so that "who read a stranger's
-- messages, and under what authority" is answerable. Claiming more than that
-- would be the kind of security theatre STRATEGY.md §6 warns about in the
-- privacy copy.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. app.vault_key — the wrapped per-vault data key, versioned
--
-- THE PLAINTEXT DEK IS NEVER STORED. Not in a column, not in a jsonb field, not
-- transiently. It exists in exactly two places: inside the KMS boundary, and in
-- the memory of a process that has just unwrapped it (bounded LRU, short TTL —
-- worker/src/crypto/cache.ts).
--
-- Two versions must be decryptable at once, because a DEK rotation re-encrypts
-- millions of rows in the background and every item is on the old version until
-- its own batch runs. `state` is that window:
--
--   active   the version every NEW seal uses. Exactly one per vault.
--   retiring the previous version. Still decryptable. At most one per vault,
--            which is what makes "two versions" a bound rather than a hope —
--            you cannot start a second rotation on top of an unfinished one.
--   retired  no item references it any more. Kept as a row for forensics; the
--            material is never handed out again (vault_key_material refuses it).
-- ---------------------------------------------------------------------------

create table app.vault_key (
  vault_id      uuid    not null references public.vault (id) on delete cascade,
  version       integer not null check (version > 0),

  -- The DEK, encrypted by the KMS key. Opaque to Postgres.
  wrapped_dek   bytea   not null,

  -- '<provider>:<algorithm>', e.g. 'aws-kms:symmetric-default' or, in
  -- development only, 'local-dev:aes-256-gcm'. Recorded so that a rewrap can
  -- tell what it is replacing and so a production row wrapped by the
  -- development wrapper is greppable in one query.
  wrap_alg      text    not null,

  -- Which CMK wrapped it. CHANGES on KMS key rotation, unchanged on DEK
  -- rotation — that asymmetry is the clearest way to tell the two apart when
  -- reading a row six months later.
  kms_key_id    text    not null,

  -- The KMS encryption context: AAD at the KMS layer, exactly as the item
  -- envelope has AAD at the body layer. Same idea, one level up — a wrapped DEK
  -- copied into another vault's row will not unwrap. Validated below rather than
  -- trusted, so the binding is a database invariant and not a convention.
  wrap_context  jsonb   not null default '{}'::jsonb,

  state         text    not null default 'active',

  created_at    timestamptz not null default clock_timestamp(),
  -- KMS key rotation writes these two and nothing else.
  rewrapped_at  timestamptz,
  rewrap_count  integer not null default 0 check (rewrap_count >= 0),
  -- DEK rotation writes these two.
  retiring_at   timestamptz,
  retired_at    timestamptz,

  primary key (vault_id, version),

  constraint vault_key_state_valid
    check (state in ('active', 'retiring', 'retired')),

  -- A tripwire, not a proof. A raw AES-256 key is exactly 32 bytes; every real
  -- wrapping produces more (local dev: 1 + 12 + 32 + 16 = 61; AWS KMS symmetric
  -- ciphertext for a 32-byte plaintext is ~184). So a 32-byte value in this
  -- column is a plaintext DEK that someone stored by mistake, and this refuses
  -- to hold it. It cannot catch a cleverly-padded mistake, and it is not meant
  -- to; it catches the mistake people actually make.
  constraint vault_key_never_plaintext
    check (octet_length(wrapped_dek) >= 56),
  constraint vault_key_wrapped_bounded
    check (octet_length(wrapped_dek) <= 4096),

  constraint vault_key_wrap_alg_shape
    check (wrap_alg ~ '^[a-z0-9][a-z0-9-]*:[a-z0-9][a-z0-9._-]*$'),
  constraint vault_key_kms_key_id_bounded
    check (length(kms_key_id) between 1 and 512),

  -- The KMS encryption context must name this exact (vault, version). This is
  -- the SQL half of the same binding the body envelope makes with its AAD.
  constraint vault_key_context_bound
    check (jsonb_typeof(wrap_context) = 'object'
           and wrap_context ->> 'vault_id'    = vault_id::text
           and wrap_context ->> 'key_version' = version::text),

  constraint vault_key_state_timestamps
    check ((state = 'retiring') <= (retiring_at is not null)
           and (state = 'retired') <= (retired_at is not null))
);

-- Exactly one active key per vault: the version every new seal writes.
create unique index vault_key_one_active
  on app.vault_key (vault_id) where state = 'active';

-- At most one retiring key per vault. This is the constraint that makes
-- "two versions can decrypt during a rotation" a hard bound: begin_dek_rotation
-- cannot run twice without finish_dek_rotation in between.
create unique index vault_key_one_retiring
  on app.vault_key (vault_id) where state = 'retiring';

comment on table app.vault_key is
  'Per-vault data key, wrapped by a KMS key (TECH.md §6). The PLAINTEXT DEK IS '
  'NEVER STORED here or anywhere else in Postgres. Zero policies and zero '
  'grants: the only route in is a SECURITY DEFINER function in schema public.';
comment on column app.vault_key.wrapped_dek is
  'KMS ciphertext of the 32-byte DEK. Opaque. Never logged, never exported, '
  'never returned to any role but service_role.';
comment on column app.vault_key.kms_key_id is
  'The CMK that produced wrapped_dek. Changes on KMS key rotation (same DEK, '
  'same version, zero item rewrites); unchanged on DEK rotation (new DEK, new '
  'version, every item re-encrypted).';

-- ---------------------------------------------------------------------------
-- 2. app.key_access_audit — who opened what, under what authority
--
-- TECH.md §6: "No message content in logs. Ever." That applies here with
-- particular force, because this is the table that exists precisely because
-- somebody read a message they do not own. There is no column in it that can
-- hold a body, a body fragment, a prompt answer or a display name, and there
-- must never be one. Counts and identifiers only.
-- ---------------------------------------------------------------------------

create table app.key_access_audit (
  id              bigint generated always as identity primary key,
  at              timestamptz not null default clock_timestamp(),
  purpose         text not null,
  -- The person the application says it is acting for. Verified by the function
  -- for moderation and export; for abuse review there is nothing to verify
  -- against, which is why that path carries a report reference instead.
  actor_person_id uuid references public.person (id) on delete set null,
  reviewer        text,
  db_role         text not null default current_user,
  vault_id        uuid,
  collection_id   uuid,
  item_id         uuid,
  item_count      integer not null default 0 check (item_count >= 0),
  key_versions    integer[] not null default '{}',
  -- An abuse report id or an export request id. An OPAQUE REFERENCE. Never a
  -- reason, never a quote, never anything a human typed about the message.
  reference       text,

  constraint audit_purpose_valid
    check (purpose in ('moderation', 'export', 'abuse_review')),
  constraint audit_reference_bounded
    check (reference is null or length(reference) between 1 and 200),
  constraint audit_reviewer_bounded
    check (reviewer is null or length(reviewer) between 1 and 200)
);

create index key_access_audit_vault_idx on app.key_access_audit (vault_id, at desc);
create index key_access_audit_item_idx  on app.key_access_audit (item_id, at desc)
  where item_id is not null;

comment on table app.key_access_audit is
  'One row per privileged decrypt (TECH.md §6.2: moderation, export, abuse '
  'review). Identifiers and counts ONLY — no message content, ever, including '
  'in `reference`, which is an opaque ticket id and not a free-text reason.';

-- ---------------------------------------------------------------------------
-- 3. Zero grants, zero policies
--
-- RLS with no policies is a default deny for every role that is not BYPASSRLS.
-- FORCE extends it to the table owner. For service_role, which IS bypassrls,
-- the boundary is the revoke below.
-- ---------------------------------------------------------------------------

alter table app.vault_key        enable row level security;
alter table app.vault_key        force  row level security;
alter table app.key_access_audit enable row level security;
alter table app.key_access_audit force  row level security;

revoke all on app.vault_key        from public, anon, authenticated, service_role;
revoke all on app.key_access_audit from public, anon, authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 4. Key lifecycle
--
-- Every one of these is a state transition guarded by a WHERE clause or an
-- explicit precondition, per TECH.md §7.1 rule 1: if the transition already
-- happened, the call succeeds having done nothing. The rotation driver retries
-- on any error and must never make things worse by doing so.
-- ---------------------------------------------------------------------------

-- Mint the first key for a vault. IDEMPOTENT: if an active key already exists
-- its version is returned and nothing is written, so a retried provision after
-- a network timeout does not orphan the first DEK. The caller has then burned
-- one KMS GenerateDataKey call for nothing, which is the correct thing to waste.
create function public.vault_key_provision(
  p_vault_id     uuid,
  p_wrapped_dek  bytea,
  p_wrap_alg     text,
  p_kms_key_id   text,
  p_wrap_context jsonb)
returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_existing integer;
begin
  select version into v_existing
    from app.vault_key
   where vault_id = p_vault_id and state = 'active';
  if v_existing is not null then
    return v_existing;
  end if;

  if not exists (select 1 from public.vault where id = p_vault_id) then
    raise exception 'vault_key_provision(): no such vault %', p_vault_id
      using errcode = '23503';
  end if;

  insert into app.vault_key (
    vault_id, version, wrapped_dek, wrap_alg, kms_key_id, wrap_context, state)
  values (
    p_vault_id, 1, p_wrapped_dek, p_wrap_alg, p_kms_key_id,
    coalesce(p_wrap_context, '{}'::jsonb), 'active');
  return 1;
end;
$$;

-- The wrapping material for one version. `p_version` null means "the active
-- one", which is what every seal wants. A RETIRED version is never returned:
-- once finish_dek_rotation has proven no item references it, handing its key
-- out again can only be a mistake or an attack.
create function public.vault_key_material(
  p_vault_id uuid,
  p_version  integer default null)
returns table (
  version      integer,
  wrapped_dek  bytea,
  wrap_alg     text,
  kms_key_id   text,
  wrap_context jsonb,
  state        text)
language sql stable security definer set search_path = ''
as $$
  select k.version, k.wrapped_dek, k.wrap_alg, k.kms_key_id, k.wrap_context, k.state
    from app.vault_key k
   where k.vault_id = p_vault_id
     and k.state in ('active', 'retiring')
     and ((p_version is null and k.state = 'active') or k.version = p_version);
$$;

-- ── ROTATION ONE: KMS KEY ROTATION ─────────────────────────────────────────
--
-- The CMK changes; the DEK does not. The caller unwraps with the old CMK and
-- rewraps the SAME 32 bytes with the new one, so every existing ciphertext in
-- public.item stays valid and ZERO ITEMS ARE REWRITTEN. The version does not
-- move, no sync_epoch is bumped, and no client notices.
--
-- This is the rotation that is cheap, and therefore the one to run on a
-- schedule. Postgres cannot verify that the plaintext DEK is unchanged (it
-- never sees either), so the guard here is structural: same (vault, version)
-- row, updated in place. A caller that rewraps a DIFFERENT key into this row
-- silently destroys the vault, which is why the TypeScript side verifies the
-- round trip before calling this — worker/src/crypto/rotation.ts.
create function public.vault_key_rewrap(
  p_vault_id     uuid,
  p_version      integer,
  p_wrapped_dek  bytea,
  p_kms_key_id   text,
  p_wrap_alg     text,
  p_wrap_context jsonb)
returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_count integer;
begin
  update app.vault_key
     set wrapped_dek  = p_wrapped_dek,
         kms_key_id   = p_kms_key_id,
         wrap_alg     = p_wrap_alg,
         wrap_context = coalesce(p_wrap_context, '{}'::jsonb),
         rewrapped_at = clock_timestamp(),
         rewrap_count = rewrap_count + 1
   where vault_id = p_vault_id
     and version  = p_version
     and state in ('active', 'retiring');
  get diagnostics v_count = row_count;

  if v_count = 0 then
    raise exception
      'vault_key_rewrap(): no live key % for vault % (retired keys are never rewrapped)',
      p_version, p_vault_id using errcode = 'P0002';
  end if;
  return v_count;
end;
$$;

-- ── ROTATION TWO, STEP 1: DEK ROTATION ─────────────────────────────────────
--
-- A new DEK, a new version, and every item body must be re-encrypted. The old
-- version goes to 'retiring' and stays decryptable for the whole background
-- pass — that window is the entire reason `state` exists.
--
-- Refuses if a rotation is already in flight: two concurrent rotations would
-- leave items on three versions, and the two-version bound is what keeps the
-- unwrap cache small and the reasoning tractable.
create function public.vault_key_begin_dek_rotation(
  p_vault_id     uuid,
  p_wrapped_dek  bytea,
  p_wrap_alg     text,
  p_kms_key_id   text,
  p_wrap_context jsonb)
returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_old integer;
  v_new integer;
begin
  -- Serialise against a concurrent rotation of the same vault.
  perform 1 from public.vault where id = p_vault_id for update;
  if not found then
    raise exception 'vault_key_begin_dek_rotation(): no such vault %', p_vault_id
      using errcode = '23503';
  end if;

  if exists (select 1 from app.vault_key
              where vault_id = p_vault_id and state = 'retiring') then
    raise exception
      'vault_key_begin_dek_rotation(): vault % already has a rotation in flight; '
      'finish it before starting another', p_vault_id using errcode = '55006';
  end if;

  select version into v_old from app.vault_key
   where vault_id = p_vault_id and state = 'active';
  if v_old is null then
    raise exception
      'vault_key_begin_dek_rotation(): vault % has no active key; provision first',
      p_vault_id using errcode = 'P0002';
  end if;

  select coalesce(max(version), 0) + 1 into v_new
    from app.vault_key where vault_id = p_vault_id;

  update app.vault_key
     set state = 'retiring', retiring_at = clock_timestamp()
   where vault_id = p_vault_id and version = v_old;

  insert into app.vault_key (
    vault_id, version, wrapped_dek, wrap_alg, kms_key_id, wrap_context, state)
  values (
    p_vault_id, v_new, p_wrapped_dek, p_wrap_alg, p_kms_key_id,
    coalesce(p_wrap_context, '{}'::jsonb), 'active');

  return v_new;
end;
$$;

-- ── ROTATION TWO, STEP 2: the background re-encrypt ────────────────────────
--
-- One bounded batch of items that are not yet on the active version. Includes
-- rows still holding plaintext `body`, so the very first seal of a vault and a
-- DEK rotation are the same loop with the same code path — one thing to get
-- right rather than two.
--
-- Deliberately not `for update skip locked`: this is a background pass over a
-- vault that is at most a few thousand rows, and apply_reseal is idempotent
-- under the active-version guard, so two overlapping workers waste effort
-- rather than corrupt anything.
create function public.vault_key_reseal_batch(
  p_vault_id uuid,
  p_limit    integer default 200)
returns table (
  item_id          uuid,
  body             jsonb,
  body_sealed      bytea,
  body_key_version integer)
language sql stable security definer set search_path = ''
as $$
  select i.id, i.body, i.body_sealed, i.body_key_version
    from public.item i
   where i.vault_id = p_vault_id
     and i.body_key_version is distinct from
         (select k.version from app.vault_key k
           where k.vault_id = p_vault_id and k.state = 'active')
   order by i.id
   limit least(greatest(coalesce(p_limit, 200), 1), 1000);
$$;

-- Write one re-sealed body. The transition is guarded, not trusted: the version
-- being written must be the vault's ACTIVE version and must match the item's
-- vault, so a batch that was read before a rotation began cannot write a body
-- sealed under a key that is on its way out.
--
-- `body` is nulled in the same statement. item_body_exactly_one (0001) means
-- there is no window in which both shapes exist, and no way to leave the
-- plaintext behind by forgetting a second UPDATE.
create function public.vault_key_apply_reseal(
  p_item_id     uuid,
  p_vault_id    uuid,
  p_sealed      bytea,
  p_key_version integer)
returns boolean
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_active integer;
  v_count  integer;
begin
  select version into v_active from app.vault_key
   where vault_id = p_vault_id and state = 'active';
  if v_active is null then
    raise exception 'vault_key_apply_reseal(): vault % has no active key', p_vault_id
      using errcode = 'P0002';
  end if;
  if v_active <> p_key_version then
    raise exception
      'vault_key_apply_reseal(): refusing to write version %; active version is %',
      p_key_version, v_active using errcode = '55006';
  end if;

  update public.item
     set body             = null,
         body_sealed      = p_sealed,
         body_key_version = p_key_version
   where id       = p_item_id
     and vault_id = p_vault_id
     and body_key_version is distinct from p_key_version;
  get diagnostics v_count = row_count;
  return v_count > 0;
end;
$$;

-- ── ROTATION TWO, STEP 3: finish, and force every client to resync ─────────
--
-- Refuses while any item is still on the old version — the retiring key may not
-- be dropped out from under a row that needs it. Then bumps vault.sync_epoch.
--
-- Why the epoch bump belongs HERE and not in step 1: a client's local rows are
-- keyed by (updated_at, id) and every re-sealed row has moved its updated_at,
-- so an incremental pull would work. The bump is not about correctness of the
-- cursor, it is about the client's cached ciphertext: a device that pulled
-- mid-rotation holds a mix of two key versions, and the cheapest correct answer
-- to "which of my rows are stale" is "all of them". C1 says the local DB is the
-- read source of truth; a resync costs one background pass and buys certainty.
create function public.vault_key_finish_dek_rotation(p_vault_id uuid)
returns jsonb
language plpgsql volatile security definer set search_path = ''
as $$
declare
  v_old       integer;
  v_new       integer;
  v_remaining bigint;
  v_epoch     bigint;
begin
  perform 1 from public.vault where id = p_vault_id for update;
  if not found then
    raise exception 'vault_key_finish_dek_rotation(): no such vault %', p_vault_id
      using errcode = '23503';
  end if;

  select version into v_old from app.vault_key
   where vault_id = p_vault_id and state = 'retiring';
  select version into v_new from app.vault_key
   where vault_id = p_vault_id and state = 'active';

  if v_old is null then
    -- Already finished, or never started. Idempotent by the guard.
    return jsonb_build_object('retired_version', null, 'active_version', v_new,
                              'sync_epoch', (select sync_epoch from public.vault
                                              where id = p_vault_id));
  end if;

  select count(*) into v_remaining from public.item
   where vault_id = p_vault_id
     and body_key_version is distinct from v_new;
  if v_remaining > 0 then
    raise exception
      'vault_key_finish_dek_rotation(): % item(s) still on a key other than v%; '
      'the retiring key must stay decryptable until the re-encrypt pass drains',
      v_remaining, v_new using errcode = '55006';
  end if;

  update app.vault_key
     set state = 'retired', retired_at = clock_timestamp()
   where vault_id = p_vault_id and version = v_old;

  update public.vault
     set sync_epoch = sync_epoch + 1
   where id = p_vault_id
  returning sync_epoch into v_epoch;

  return jsonb_build_object('retired_version', v_old, 'active_version', v_new,
                            'sync_epoch', v_epoch);
end;
$$;

-- ---------------------------------------------------------------------------
-- 5. The three bounded, audited decrypt paths (TECH.md §6.2)
--
-- Each returns the sealed rows AND the wrapping material for the versions those
-- rows use, in one call, so the application never needs a second, unaudited
-- fetch of the key. Each writes exactly one audit row. Each is bounded to the
-- smallest set the product actually requires:
--
--   moderation    → one collection.   Organizer authority is CHECKED.
--   export        → one vault.        Ownership is CHECKED.
--   abuse review  → ONE item.         Nothing to check against, so it demands a
--                                     report reference and records the reviewer.
--
-- None of these is granted to authenticated. The web server holds service_role,
-- authorises the request, and passes the actor in; the function then verifies
-- that claim against the database rather than believing it. An organizer with a
-- browser devtools console and the publishable key cannot reach any of them.
-- ---------------------------------------------------------------------------

-- Shared shape. The `key` fields repeat per row, which is redundant on the wire
-- and worth it: it makes each row self-describing, so the application cannot mix
-- up which wrapped key opens which ciphertext during a rotation window.
create function public.open_for_moderation(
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

  -- The audit INSERT is a data-modifying CTE rather than a separate statement:
  -- Postgres runs those exactly once and always to completion, whether or not
  -- the outer query reads their output, so there is no arrangement of an early
  -- return, a LIMIT or a client that abandons the cursor which yields rows
  -- without the audit row. Auditing after the fact would have all three holes.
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

-- FEATURES.md §4.3: export is always available. That makes it the highest-volume
-- privileged decrypt in the product, and the one most worth being able to
-- account for afterwards — "my whole vault was exported" is a thing an owner
-- should be able to be told the truth about.
--
-- It opens exactly what the owner may already read: `revealed_at is not null`,
-- the same gate item_select_owner (0002_rls.sql) puts on every other
-- owner-facing read, and therefore the same set public.export_vault() returns.
-- Without it this function is a hole straight through the reveal gate — an
-- unrevealed birthday message handed over two weeks early, a pending one no
-- organizer has approved (FEATURES.md §4.6) — with an audit row calling it
-- 'export'. A full dump including unrevealed and pending items, if it is ever
-- genuinely needed, is a different function with its own audit `purpose`.
create function public.open_for_export(
  p_actor_person_id uuid,
  p_vault_id        uuid,
  p_request_ref     text default null,
  p_limit           integer default 2000)
returns table (
  item_id          uuid,
  body             jsonb,
  body_sealed      bytea,
  body_key_version integer,
  created_at       timestamptz,
  wrapped_dek      bytea,
  wrap_alg         text,
  kms_key_id       text,
  wrap_context     jsonb)
language plpgsql volatile security definer set search_path = ''
as $$
begin
  if not exists (select 1 from public.vault v
                  where v.id = p_vault_id
                    and v.owner_person_id = p_actor_person_id) then
    raise exception 'open_for_export(): person % does not own vault %',
      p_actor_person_id, p_vault_id using errcode = '42501';
  end if;

  return query
  with r as (
    select i.id as item_id, i.body, i.body_sealed, i.body_key_version,
           i.created_at, k.wrapped_dek, k.wrap_alg, k.kms_key_id, k.wrap_context
      from public.item i
      left join app.vault_key k
        on k.vault_id = i.vault_id
       and k.version  = i.body_key_version
       and k.state in ('active', 'retiring')
     where i.vault_id = p_vault_id
       and i.revealed_at is not null
     order by i.created_at, i.id
     limit least(greatest(coalesce(p_limit, 2000), 1), 5000)
  ), a as (
    insert into app.key_access_audit (
      purpose, actor_person_id, vault_id, item_count, reference, key_versions)
    select 'export', p_actor_person_id, p_vault_id,
           (select count(*) from r)::integer, nullif(btrim(p_request_ref), ''),
           coalesce((select array_agg(distinct r2.body_key_version)
                       from r r2 where r2.body_key_version is not null),
                    '{}'::integer[])
    returning 1
  )
  select r.item_id, r.body, r.body_sealed, r.body_key_version, r.created_at,
         r.wrapped_dek, r.wrap_alg, r.kms_key_id, r.wrap_context
    from r;
end;
$$;

-- Abuse review is the one path with no owner to authorise it — a reviewer is
-- staff, acting on a report, against a message nobody has consented to show
-- them. So the bound is as tight as the flow allows: exactly ONE item, a
-- reviewer identity, and a report reference that is mandatory. The reference is
-- an opaque ticket id; if a free-text reason were ever put here it would be
-- content about a message sitting in a table nobody thinks of as content.
create function public.open_for_abuse_review(
  p_reviewer   text,
  p_item_id    uuid,
  p_report_ref text)
returns table (
  item_id          uuid,
  vault_id         uuid,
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
  v_vault uuid;
  v_ver   integer;
begin
  if coalesce(btrim(p_reviewer), '') = '' then
    raise exception 'open_for_abuse_review(): a reviewer identity is required'
      using errcode = '22023';
  end if;
  if coalesce(btrim(p_report_ref), '') = '' then
    raise exception 'open_for_abuse_review(): a report reference is required — '
      'no message is opened without one' using errcode = '22023';
  end if;

  select i.vault_id, i.body_key_version into v_vault, v_ver
    from public.item i where i.id = p_item_id;
  if v_vault is null then
    raise exception 'open_for_abuse_review(): no such item %', p_item_id
      using errcode = 'P0002';
  end if;

  insert into app.key_access_audit (
    purpose, reviewer, vault_id, item_id, item_count, reference, key_versions)
  values ('abuse_review', btrim(p_reviewer), v_vault, p_item_id, 1,
          btrim(p_report_ref),
          case when v_ver is null then '{}'::integer[] else array[v_ver] end);

  return query
    select i.id, i.vault_id, i.body, i.body_sealed, i.body_key_version,
           k.wrapped_dek, k.wrap_alg, k.kms_key_id, k.wrap_context
      from public.item i
      left join app.vault_key k
        on k.vault_id = i.vault_id
       and k.version  = i.body_key_version
       and k.state in ('active', 'retiring')
     where i.id = p_item_id;
end;
$$;

-- Read-only view of the audit for an operator. Separate function so that
-- "read the audit" is not the same privilege as "open a message".
create function public.key_access_audit_for_vault(
  p_vault_id uuid,
  p_limit    integer default 200)
returns table (
  at            timestamptz,
  purpose       text,
  actor_person_id uuid,
  reviewer      text,
  collection_id uuid,
  item_id       uuid,
  item_count    integer,
  reference     text)
language sql stable security definer set search_path = ''
as $$
  select a.at, a.purpose, a.actor_person_id, a.reviewer, a.collection_id,
         a.item_id, a.item_count, a.reference
    from app.key_access_audit a
   where a.vault_id = p_vault_id
   order by a.at desc
   limit least(greatest(coalesce(p_limit, 200), 1), 1000);
$$;

-- ---------------------------------------------------------------------------
-- 6. EXECUTE privileges — service_role and nothing else
--
-- Postgres grants EXECUTE to PUBLIC on every new function. 0005 exists because
-- that default made the payment gate bypassable, so every function above is
-- revoked before it is granted. supabase/tests/03_free_scheduling.sql TEST 12
-- enforces the class: no SECURITY DEFINER function in `public` outside the
-- contributor allowlist may be anon-executable. Nothing here is.
--
-- Note that 0003's blanket `grant execute on all functions in schema public to
-- service_role` ran before these functions existed, so each needs its own grant.
-- ---------------------------------------------------------------------------

do $$
declare fn text;
begin
  foreach fn in array array[
    'public.vault_key_provision(uuid, bytea, text, text, jsonb)',
    'public.vault_key_material(uuid, integer)',
    'public.vault_key_rewrap(uuid, integer, bytea, text, text, jsonb)',
    'public.vault_key_begin_dek_rotation(uuid, bytea, text, text, jsonb)',
    'public.vault_key_reseal_batch(uuid, integer)',
    'public.vault_key_apply_reseal(uuid, uuid, bytea, integer)',
    'public.vault_key_finish_dek_rotation(uuid)',
    'public.open_for_moderation(uuid, uuid, integer)',
    'public.open_for_export(uuid, uuid, text, integer)',
    'public.open_for_abuse_review(text, uuid, text)',
    'public.key_access_audit_for_vault(uuid, integer)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated', fn);
    execute format('grant execute on function %s to service_role', fn);
  end loop;
end $$;
