-- ============================================================================
-- 0001_schema.sql — object model (FEATURES.md §3, corrections in §3.1)
--                   and the commit-ordered sync stamp (TECH.md §5.1)
--
-- VERIFICATION NOTE. Docker/colima is not running on this machine, so the
-- Supabase local stack was never started. This file WAS applied end to end to a
-- throwaway PostgreSQL 17.11 cluster with a minimal `auth` shim, so its syntax,
-- dependency order, constraints and triggers are executed-verified. What is NOT
-- verified here: behaviour under the real Supabase roles/GUCs, and PostgREST
-- exposure. See the notes at the top of 0002 and 0004.
--
-- Conventions used throughout:
--   * every vault-scoped ("synced") table carries vault_id, updated_at, and an
--     index on (vault_id, updated_at, id) — the sync cursor of TECH.md §5.
--   * updated_at is NEVER now(). It is allocated by app.stamp() under the vault
--     row lock. See §5.1 below and the comment on app.stamp.
--   * clock_timestamp(), not now(), for every default that means "the wall
--     clock right now" — now() is transaction-start time.
-- ============================================================================

create schema if not exists app;
comment on schema app is
  'Server-side internals: the stamp allocator, RLS helpers, scheduler. Never '
  'exposed through the Data API (see config.toml [api].schemas) and USAGE is '
  'not granted to anon/authenticated (0002).';

revoke all on schema app from public;

-- ---------------------------------------------------------------------------
-- 1. Enumerations
--
-- FEATURES.md §3.1: three of the ten corrections are about enumerations that
-- were wrong. Native enum types are used so the wrong value cannot be written
-- at all — most importantly relationship_kind, which has exactly two values.
-- ---------------------------------------------------------------------------

create type public.item_type as enum (
  'appreciation', 'note', 'photo', 'saved_message', 'audio', 'video', 'milestone');

create type public.provenance as enum ('collected', 'direct', 'imported', 'self');

create type public.date_precision as enum ('day', 'month', 'year', 'unknown');

-- The three actors. Deliberately three types on three columns; see item.
create type public.item_visibility  as enum ('normal', 'archived', 'hidden');
create type public.moderation_state as enum ('pending', 'approved', 'rejected', 'auto_held');

-- CORRECTION 3.1: 'blocked' is NOT a kind. It exists only in relationship_state.
create type public.relationship_kind  as enum ('contributor', 'trusted');
create type public.relationship_state as enum ('active', 'archived', 'deceased', 'blocked');

create type public.media_state      as enum ('pending', 'uploaded', 'missing', 'quarantined');
create type public.collection_state as enum (
  'draft', 'collecting', 'moderating', 'scheduled', 'revealed', 'cancelled');
create type public.surfacing_channel as enum ('widget', 'notification', 'in_app');

create type public.tombstone_reason as enum (
  'blocked_contributor', 'moderation_rejected', 'owner_deleted', 'author_revoked',
  'legal_erasure');

-- ---------------------------------------------------------------------------
-- 2. Validators used inside CHECK constraints — must be IMMUTABLE
-- ---------------------------------------------------------------------------

-- CORRECTION 3.1: blackout_dates is recurrence-aware. A flat date list protects
-- the first death anniversary and then fails on precisely the day the feature
-- exists for. Three shapes:
--   {"kind":"annual",        "month":3,"day":14}
--   {"kind":"once",          "date":"2027-03-14"}
--   {"kind":"annual_window", "start_month":12,"start_day":20,
--                            "end_month":1,"end_day":5}      -- may wrap the year
-- An optional "label" is allowed on all three and is never surfaced anywhere.
create function app.blackout_dates_valid(p_rules jsonb)
returns boolean
language sql
immutable
parallel safe
as $$
  select p_rules is not null
     and jsonb_typeof(p_rules) = 'array'
     and not exists (
       select 1
         from jsonb_array_elements(p_rules) as e
        where not (
          jsonb_typeof(e) = 'object'
          and case e->>'kind'
                when 'once' then
                  (e->>'date') ~ '^\d{4}-\d{2}-\d{2}$'
                when 'annual' then
                  (e->>'month') ~ '^\d{1,2}$' and (e->>'month')::int between 1 and 12
                  and (e->>'day') ~ '^\d{1,2}$' and (e->>'day')::int between 1 and 31
                when 'annual_window' then
                  (e->>'start_month') ~ '^\d{1,2}$' and (e->>'start_month')::int between 1 and 12
                  and (e->>'start_day') ~ '^\d{1,2}$' and (e->>'start_day')::int between 1 and 31
                  and (e->>'end_month') ~ '^\d{1,2}$' and (e->>'end_month')::int between 1 and 12
                  and (e->>'end_day') ~ '^\d{1,2}$' and (e->>'end_day')::int between 1 and 31
                else false
              end
        )
     );
$$;

-- The runtime half of the same correction: does a local date fall in a blackout?
-- Used by the surfacing engine (which also lives in shared/, per TECH.md §4 —
-- this is the server-side reference implementation of the same rule).
create function app.is_blackout(p_rules jsonb, p_local_date date)
returns boolean
language sql
immutable
parallel safe
as $$
  select exists (
    select 1
      from jsonb_array_elements(coalesce(p_rules, '[]'::jsonb)) as e
     where case e->>'kind'
             when 'once'   then (e->>'date')::date = p_local_date
             when 'annual' then (e->>'month')::int = extract(month from p_local_date)::int
                            and (e->>'day')::int   = extract(day   from p_local_date)::int
             when 'annual_window' then
               -- Compare on (month, day) ordinals so the rule repeats every year.
               -- A window whose end precedes its start wraps across new year.
               case when ((e->>'start_month')::int * 100 + (e->>'start_day')::int)
                      <= ((e->>'end_month')::int * 100 + (e->>'end_day')::int)
                    then (extract(month from p_local_date)::int * 100
                          + extract(day from p_local_date)::int)
                         between ((e->>'start_month')::int * 100 + (e->>'start_day')::int)
                             and ((e->>'end_month')::int * 100 + (e->>'end_day')::int)
                    else (extract(month from p_local_date)::int * 100
                          + extract(day from p_local_date)::int)
                         >= ((e->>'start_month')::int * 100 + (e->>'start_day')::int)
                      or (extract(month from p_local_date)::int * 100
                          + extract(day from p_local_date)::int)
                         <= ((e->>'end_month')::int * 100 + (e->>'end_day')::int)
               end
             else false
           end
  );
$$;

-- IANA timezone validation. pg_timezone_names is a runtime view, so this is
-- STABLE, not IMMUTABLE, and therefore cannot appear in a CHECK constraint —
-- which is exactly why FEATURES.md §3.1 specifies a trigger.
create function app.is_iana_timezone(p_tz text)
returns boolean
language sql
stable
as $$
  select p_tz is not null
     and p_tz not like 'posix/%'
     and p_tz not like 'right/%'
     and p_tz <> 'Factory'
     and exists (select 1 from pg_catalog.pg_timezone_names n where n.name = p_tz);
$$;

create function app.assert_iana_timezone(p_tz text, p_what text)
returns void
language plpgsql
stable
as $$
begin
  if not app.is_iana_timezone(p_tz) then
    raise exception '% is not a valid IANA timezone: %', p_what, p_tz
      using errcode = '22023';
  end if;
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. Person
--
-- CORRECTION 3.1: Person had no timezone, which the reveal scheduler requires.
-- NOT NULL, IANA-validated by trigger (below).
-- A Person may exist with no account: a contributor who never signed up is
-- still a Person, so auth_user_id is nullable.
-- ---------------------------------------------------------------------------

create table public.person (
  id             uuid primary key default gen_random_uuid(),
  auth_user_id   uuid unique references auth.users (id) on delete set null,
  display_name   text not null check (length(btrim(display_name)) between 1 and 120),
  timezone       text not null check (timezone ~ '^[A-Za-z0-9+_/-]{1,64}$'),
  locale         text not null default 'en'
                   check (locale ~ '^[a-z]{2,3}(-[A-Za-z0-9]{2,8})*$'),
  created_at     timestamptz not null default clock_timestamp(),
  updated_at     timestamptz not null default clock_timestamp()
);

comment on column public.person.timezone is
  'IANA name, NOT NULL, validated by trigger t_person_timezone. Reveals fire in '
  'the recipient''s local time (FEATURES.md §3.1, TECH.md §3.1).';
comment on column public.person.auth_user_id is
  'NULL for a contributor who never signed up. Contributors never authenticate '
  '(TECH.md §8).';

-- ---------------------------------------------------------------------------
-- 4. Vault — and the monotonic stamp source
-- ---------------------------------------------------------------------------

create table public.vault (
  id              uuid primary key default gen_random_uuid(),
  owner_person_id uuid not null references public.person (id) on delete restrict,
  surfacing_prefs jsonb not null default '{}'::jsonb
                    check (jsonb_typeof(surfacing_prefs) = 'object'),
  change_clock    timestamptz not null default clock_timestamp(),
  sync_epoch      bigint not null default 1 check (sync_epoch > 0),
  purged_before   timestamptz not null default '-infinity'::timestamptz,
  created_at      timestamptz not null default clock_timestamp(),
  updated_at      timestamptz not null default clock_timestamp()
);

create unique index vault_owner_person_id_key on public.vault (owner_person_id);

comment on column public.vault.change_clock is
  'The monotonic stamp source (TECH.md §5.1). Allocated only by app.stamp() '
  'under this row''s lock, which is held to commit — so updated_at across every '
  'table in this vault is strictly commit-ordered and a (updated_at, id) cursor '
  'can never skip a row.';
comment on column public.vault.sync_epoch is
  'Bump to force every client to full-resync.';
comment on column public.vault.purged_before is
  'Tombstones older than this are gone; a client whose cursor predates it must '
  'full-resync.';

-- THE stamp allocator. TECH.md §5.1.
--
-- updated_at = now() is a correctness bug, not a style choice: now() is
-- transaction-START time and transactions commit out of order, so a client
-- cursor over (updated_at, id) permanently skips rows that committed late.
-- That is a message lost forever, silently — the worst failure this product
-- has. Allocating under the vault row lock makes the stamp commit-ordered.
--
-- SECURITY DEFINER so the anonymous contributor submit path can stamp without
-- any privilege on public.vault. search_path = '' so nothing is resolved
-- through a caller-controlled path.
create function app.stamp(p_vault_id uuid)
returns timestamptz
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_stamp timestamptz;
begin
  update public.vault
     set change_clock = greatest(clock_timestamp(),
                                 change_clock + interval '1 microsecond')
   where id = p_vault_id
  returning change_clock into v_stamp;

  if v_stamp is null then
    raise exception 'app.stamp(): no such vault %', p_vault_id
      using errcode = '23503';
  end if;
  return v_stamp;
end;
$$;

-- Generic touch trigger for every vault-scoped table.
-- TG_ARGV[0] names the vault column, because public.collection calls it
-- recipient_vault_id (FEATURES.md §3).
create function app.touch()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_col   text := coalesce(tg_argv[0], 'vault_id');
  v_vault uuid;
begin
  v_vault := (to_jsonb(new) ->> v_col)::uuid;
  if v_vault is null then
    raise exception 'app.touch(): %.% has a null %',
      tg_table_schema, tg_table_name, v_col using errcode = '23502';
  end if;
  new.updated_at := app.stamp(v_vault);
  return new;
end;
$$;

-- The vault stamps itself: calling app.stamp() from a trigger ON vault would
-- recurse. A change to change_clock means app.stamp() allocated it already;
-- anything else is an ordinary write and gets its own allocation here.
create function app.touch_vault()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if tg_op = 'INSERT' then
    new.change_clock := greatest(clock_timestamp(),
                                 coalesce(new.change_clock, '-infinity'::timestamptz)
                                   + interval '1 microsecond');
  elsif new.change_clock is not distinct from old.change_clock then
    new.change_clock := greatest(clock_timestamp(),
                                 old.change_clock + interval '1 microsecond');
  end if;
  new.updated_at := new.change_clock;
  return new;
end;
$$;

create trigger t_touch_vault
  before insert or update on public.vault
  for each row execute function app.touch_vault();

-- FEATURES.md §3.1: person.timezone is IANA-validated by trigger, because the
-- validator reads pg_timezone_names and is therefore STABLE, not IMMUTABLE, and
-- cannot live in a CHECK constraint.
create function app.assert_person_timezone()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform app.assert_iana_timezone(new.timezone, 'person.timezone');
  return new;
end;
$$;

create trigger t_person_timezone
  before insert or update of timezone on public.person
  for each row execute function app.assert_person_timezone();

-- person is not vault-scoped, so it has no commit-ordered stamp of its own.
create function app.touch_plain()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  new.updated_at := clock_timestamp();
  return new;
end;
$$;

create trigger t_person_touch
  before insert or update on public.person
  for each row execute function app.touch_plain();

-- ---------------------------------------------------------------------------
-- 5. Prompt — reference data
--
-- CORRECTION 3.1: prompt_id was nullable and required three paragraphs below.
-- It is NOT NULL with sentinels, because nullable means the Stage-2 themes
-- GROUP BY silently drops every self-authored item (TECH.md §6.1).
-- Only ids live here. The strings themselves are translated resources
-- (PROMPTS.md §6) and never a database concern.
-- ---------------------------------------------------------------------------

create table public.prompt (
  id              text primary key check (id ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$'),
  category        text not null check (category in ('anchor', 'sentinel')),
  ordinal         integer not null,
  current_version integer not null default 1 check (current_version > 0),
  active          boolean not null default true,
  created_at      timestamptz not null default clock_timestamp()
);

-- The five anchors plus the escape hatch, in PROMPTS.md §2 order. Ordering is
-- itself a lever (PROMPTS.md §7), hence an explicit ordinal.
insert into public.prompt (id, category, ordinal) values
  ('anchor.showed_up',      'anchor', 10),
  ('anchor.good_at',        'anchor', 20),
  ('anchor.moment',         'anchor', 30),
  ('anchor.said',           'anchor', 40),
  ('anchor.gone_worse',     'anchor', 50),
  ('anchor.something_else', 'anchor', 60),
  -- Sentinels. FEATURES.md §3: prompt_id is NOT NULL, so self-authored and
  -- imported items carry one of these rather than a null.
  ('self.photo',            'sentinel', 100),
  ('self.note',             'sentinel', 110),
  ('self.milestone',        'sentinel', 120),
  ('import.screenshot',     'sentinel', 130),
  ('direct.freeform',       'sentinel', 140);

-- ---------------------------------------------------------------------------
-- 6. Collection
--
-- CORRECTION 3.1: reveal_at as a frozen instant fires on the wrong local day
-- when tzdata changes. Store the INTENT — (local_date, local_time, timezone) —
-- and DERIVE reveal_at, recomputed nightly (TECH.md §7.1 rule 2).
-- ---------------------------------------------------------------------------

create table public.collection (
  id                   uuid primary key default gen_random_uuid(),
  organizer_person_id  uuid not null references public.person (id) on delete restrict,
  recipient_person_id  uuid not null references public.person (id) on delete restrict,
  recipient_vault_id   uuid not null references public.vault (id) on delete cascade,

  occasion             text not null default 'birthday'
                         check (occasion ~ '^[a-z][a-z0-9_]{1,31}$'),
  deadline_at          timestamptz,

  -- the INTENT
  reveal_local_date    date not null,
  reveal_local_time    time not null default '09:00',
  reveal_timezone      text not null check (reveal_timezone ~ '^[A-Za-z0-9+_/-]{1,64}$'),
  -- DERIVED by trigger t_collection_reveal_at; recomputed nightly by
  -- app.recompute_reveal_instants() in 0004.
  reveal_at            timestamptz not null,

  state                public.collection_state not null default 'draft',
  surprise             boolean not null default true,

  -- Payment gates SCHEDULING, not firing (STRATEGY.md §3). Nothing in the
  -- reveal path reads these columns; see app.execute_reveal() in 0004.
  paid                 boolean not null default false,
  paid_at              timestamptz,
  currency             text check (currency ~ '^[A-Z]{3}$'),
  amount_minor         bigint check (amount_minor >= 0),
  payment_provider     text check (payment_provider in ('razorpay', 'paddle')),
  payment_ref          text,

  -- set by app.execute_reveal when it reveals with moderation outstanding
  moderation_outstanding_at timestamptz,

  created_at           timestamptz not null default clock_timestamp(),
  updated_at           timestamptz not null,

  constraint collection_paid_shape check (
    (paid is false and paid_at is null)
    or (paid is true and paid_at is not null and currency is not null
        and payment_provider is not null)),
  constraint collection_distinct_parties check (organizer_person_id <> recipient_person_id
                                                or surprise is false)
);

create function app.derive_reveal_at()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform app.assert_iana_timezone(new.reveal_timezone, 'collection.reveal_timezone');
  -- If the intended local time does not exist (a DST spring-forward gap),
  -- Postgres maps it forward into the following hour. That keeps the reveal on
  -- the correct local DAY, which is the property that matters (TECH.md §7.1).
  new.reveal_at := (new.reveal_local_date + new.reveal_local_time)
                     at time zone new.reveal_timezone;
  return new;
end;
$$;

create trigger t_collection_reveal_at
  before insert or update of reveal_local_date, reveal_local_time, reveal_timezone
  on public.collection
  for each row execute function app.derive_reveal_at();

-- recipient_vault_id and recipient_person_id are two references to ONE person,
-- and nothing above ties them together. Both are plain foreign keys, so a
-- collection could name one person as the recipient and deliver every
-- contribution into a different person's vault: submit_contribution writes the
-- item AND a `relationship` row into whatever vault the collection points at.
-- The realistic failure is not an attack, it is a client that pairs the wrong
-- two ids and delivers a whole birthday into a stranger's vault, with no error
-- and nothing to notice. TECH.md §6 puts tenant isolation in the database, so
-- it is enforced here rather than in the insert policy: a WITH CHECK cannot see
-- across tables cheaply, and a trigger also covers service_role and the seed.
--
-- This is morally the composite foreign key
--   (recipient_person_id, recipient_vault_id) → vault (owner_person_id, id)
-- which Postgres would enforce natively given a unique key on
-- vault (owner_person_id, id). That key is deliberately not added: a person may
-- own more than one vault later (FEATURES.md §2), and the shape of that key
-- would quietly forbid nothing while implying otherwise.
create function app.assert_recipient_owns_vault()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if not exists (select 1 from public.vault v
                  where v.id = new.recipient_vault_id
                    and v.owner_person_id = new.recipient_person_id) then
    raise exception
      'recipient_vault_id % is not owned by recipient_person_id %',
      new.recipient_vault_id, new.recipient_person_id using errcode = '23514';
  end if;
  return new;
end;
$$;

create trigger t_collection_recipient_owns_vault
  before insert or update of recipient_person_id, recipient_vault_id
  on public.collection
  for each row execute function app.assert_recipient_owns_vault();

create trigger t_collection_touch
  before insert or update on public.collection
  for each row execute function app.touch('recipient_vault_id');

create index collection_sync_idx on public.collection (recipient_vault_id, updated_at, id);
create index collection_organizer_idx on public.collection (organizer_person_id, created_at desc);
create index collection_reveal_due_idx on public.collection (reveal_at)
  where state = 'scheduled';

-- ---------------------------------------------------------------------------
-- 7. CollectionLink
--
-- CORRECTION / TECH.md §6: contributor links carry an opaque secret, not a JWT,
-- and ONLY its hash is stored. The secret is never persisted, which is also why
-- this table is deliberately NOT synced to any client: a link can be displayed
-- exactly once, at mint time. Re-showing it is impossible by construction.
-- ---------------------------------------------------------------------------

create table public.collection_link (
  id               uuid primary key default gen_random_uuid(),
  collection_id    uuid not null references public.collection (id) on delete cascade,
  token_hash       bytea not null unique check (octet_length(token_hash) = 32),
  expires_at       timestamptz,
  revoked_at       timestamptz,
  max_submissions  integer check (max_submissions > 0),
  submission_count integer not null default 0 check (submission_count >= 0),
  created_at       timestamptz not null default clock_timestamp(),
  updated_at       timestamptz not null default clock_timestamp()
);

comment on column public.collection_link.token_hash is
  'sha256 of the opaque link secret. The secret itself is NEVER stored '
  '(TECH.md §6). Per-link revocation and the rate-limiting hook are the reason '
  'this is a row rather than a signed token.';
comment on column public.collection_link.submission_count is
  'Abuse control only (TECH.md §6, FEATURES.md §4.6). Never surfaced to any '
  'human — DESIGN.md §13 forbids counters in the product.';

create trigger t_collection_link_touch
  before insert or update on public.collection_link
  for each row execute function app.touch_plain();

create index collection_link_collection_idx on public.collection_link (collection_id);

-- ---------------------------------------------------------------------------
-- 8. Item — the atom (FEATURES.md §2 P1)
-- ---------------------------------------------------------------------------

create table public.item (
  id                 uuid primary key default gen_random_uuid(),
  vault_id           uuid not null references public.vault (id) on delete cascade,
  type               public.item_type not null,
  author_person_id   uuid references public.person (id) on delete restrict,

  -- CORRECTION 3.1, and the single most important flag in the schema.
  -- STORED. Never a generated column and never derived from
  -- (author_person_id = owner): an imported screenshot is authored by someone
  -- else but added by the owner, and a note-to-self is authored by the owner
  -- but is not appreciation. Type-weighted surfacing (FEATURES.md §1.1) depends
  -- entirely on this column being an explicit fact rather than an inference.
  authored_by_owner  boolean not null,

  provenance         public.provenance not null,

  -- CORRECTION 3.1: body_text as one field loses the two-field scaffold that
  -- PROMPTS.md §2 forces and that the one-at-a-time reader and the printed book
  -- both need. Structured JSON inside the envelope.
  body               jsonb,
  -- Envelope encryption (TECH.md §6): once the per-vault data key is wired in,
  -- the same structured object is sealed here instead. Exactly one of the two
  -- is present, so the transition is a migration of rows, not of shape.
  body_sealed        bytea,
  body_key_version   integer check (body_key_version > 0),
  body_lang          text not null default 'en'
                       check (body_lang ~ '^[a-z]{2,3}(-[A-Za-z0-9]{2,8})*$'),

  -- CORRECTION 3.1: nullable. An item need NOT belong to a collection (P1) —
  -- imports, direct messages and self-authored cards need no model change.
  collection_id      uuid references public.collection (id) on delete set null,
  submitted_via_link_id uuid references public.collection_link (id) on delete set null,

  -- CORRECTION 3.1: NOT NULL, with sentinels for self-authored items.
  prompt_id          text not null references public.prompt (id) on delete restrict,
  prompt_version     integer not null default 1 check (prompt_version > 0),

  created_at         timestamptz not null default clock_timestamp(),

  -- CORRECTION 3.1: event_date is separate from created_at. "A moment I still
  -- think about" has a when, and it is not the day it was typed.
  event_date           date,
  event_date_precision public.date_precision not null default 'unknown',

  -- ---- three separate states, three different actors -------------------
  -- CORRECTION 3.1, and the one that prevents silent data corruption: one
  -- column would mean the reveal job writes the column the owner writes, so a
  -- stale offline device could un-hide a blocked ex's message or fire a reveal
  -- early. Column-level GRANTs in 0002 give each actor only its own column.
  visibility         public.item_visibility  not null default 'normal',   -- OWNER
  moderation_state   public.moderation_state not null default 'pending',  -- ORGANIZER
  revealed_at        timestamptz,                                         -- CLOCK
  -- Deliberately NO cross-column check constraint between these three. They are
  -- three independent facts written by three actors at three times; coupling
  -- them in a constraint would reintroduce exactly the collapse §3.1 corrects.

  -- ---- Consent (FEATURES.md §3, P3) ------------------------------------
  consent_surfaceable_unprompted boolean not null default true,
  consent_printable              boolean not null default true,
  consent_author_revocable       boolean not null default true,
  -- CORRECTION 3.1: author_revocable had no mechanism. A contributor has no
  -- account and no way back in, so the flag was decorative. It needs a receipt
  -- token issued at submit time — only the hash is kept; the receipt secret is
  -- returned to the contributor once and never persisted. See
  -- public.revoke_by_receipt() in 0003.
  receipt_token_hash bytea unique check (octet_length(receipt_token_hash) = 32),

  updated_at         timestamptz not null,

  constraint item_body_exactly_one check ((body is not null) <> (body_sealed is not null)),
  constraint item_body_sealed_versioned check ((body_sealed is null) = (body_key_version is null)),
  constraint item_body_shape check (
    body is null or (
      jsonb_typeof(body) = 'object'
      and jsonb_typeof(body -> 'what_happened')   = 'string'
      and jsonb_typeof(body -> 'why_it_mattered') = 'string'
    )),
  constraint item_event_date_precision check (
    (event_date is null and event_date_precision = 'unknown')
    or (event_date is not null and event_date_precision <> 'unknown')),
  constraint item_collected_has_collection check (
    provenance <> 'collected' or collection_id is not null)
);

comment on column public.item.authored_by_owner is
  'STORED, always. FEATURES.md §3.1: not derivable from author_person_id.';
comment on column public.item.moderation_state is
  'The ORGANIZER''s column. Moderation lives on the ITEM, not the collection, '
  'because FEATURES.md §4.6 moderates every message.';
comment on column public.item.revealed_at is
  'The CLOCK''s column. Written only by app.item_defaults() for items that '
  'belong to no collection, by app.execute_reveal() (0004), and by '
  'app.reveal_late_approvals() (0004) for an item approved after its '
  'collection already revealed — which is still the clock''s decision, since '
  'that collection''s moment has demonstrably arrived.';

-- Contributed items may never arrive pre-approved or pre-revealed; items that
-- belong to no collection have no organizer and no reveal moment to wait for.
create function app.item_defaults()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.collection_id is null then
    new.moderation_state := 'approved';
    new.revealed_at := coalesce(new.revealed_at, clock_timestamp());
  else
    new.moderation_state := 'pending';
    new.revealed_at := null;
  end if;
  return new;
end;
$$;

create trigger t_item_defaults
  before insert on public.item
  for each row execute function app.item_defaults();

-- A COLLECTED item was written by a contributor who was shown the anchors and
-- nothing else (PROMPTS.md §2), so its prompt_id must be an anchor. The
-- sentinels mean "self-authored or imported" (FEATURES.md §3.1) and a collected
-- row carrying one is not a policy violation, it is a corrupt measurement — and
-- prompt_id is the highest-leverage thing this product ever learns (§3.1). A
-- trigger rather than a CHECK because the category lives in public.prompt, and
-- so that the invariant also holds for service_role and the seed path.
-- `active` is deliberately NOT part of the test: retiring an anchor must never
-- make the items it already produced unwritable.
create function app.assert_collected_prompt_is_anchor()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.provenance = 'collected'
     and not exists (select 1 from public.prompt p
                      where p.id = new.prompt_id and p.category = 'anchor') then
    raise exception 'a collected item must carry an anchor prompt, not %',
      new.prompt_id using errcode = '23514';
  end if;
  return new;
end;
$$;

create trigger t_item_collected_anchor
  before insert or update of provenance, prompt_id on public.item
  for each row execute function app.assert_collected_prompt_is_anchor();

create trigger t_item_touch
  before insert or update on public.item
  for each row execute function app.touch('vault_id');

create index item_sync_idx        on public.item (vault_id, updated_at, id);
create index item_collection_idx  on public.item (collection_id)
  where collection_id is not null;
create index item_author_idx      on public.item (vault_id, author_person_id);
-- Surfacing reads: weights key on (authored_by_owner, type), so does the index.
create index item_surfacing_idx   on public.item (vault_id, authored_by_owner, type)
  where visibility = 'normal' and revealed_at is not null;
create index item_event_date_idx  on public.item (vault_id, event_date)
  where event_date is not null;

-- ---------------------------------------------------------------------------
-- 9. MediaObject + ItemMedia
--
-- CORRECTION 3.1: media_refs[] cannot carry a foreign key, upload state, byte
-- size, content hash or key version — all of which the R2 flow needs. Tables.
-- ---------------------------------------------------------------------------

create table public.media_object (
  id                 uuid primary key default gen_random_uuid(),
  vault_id           uuid not null references public.vault (id) on delete cascade,
  r2_key             text not null unique check (length(r2_key) between 1 and 512),
  content_hash       bytea check (octet_length(content_hash) = 32),
  byte_size          bigint check (byte_size > 0),
  mime               text check (mime ~ '^[a-z]+/[a-z0-9.+-]+$'),
  width_px           integer check (width_px > 0),
  height_px          integer check (height_px > 0),
  duration_ms        integer check (duration_ms > 0),
  state              public.media_state not null default 'pending',
  wrapped_object_key bytea,
  key_version        integer check (key_version > 0),
  -- R2 grace period so in-flight signed URLs do not 404.
  purge_after        timestamptz,
  created_at         timestamptz not null default clock_timestamp(),
  updated_at         timestamptz not null,
  constraint media_uploaded_has_bytes check (
    state <> 'uploaded' or (byte_size is not null and content_hash is not null))
);

create trigger t_media_object_touch
  before insert or update on public.media_object
  for each row execute function app.touch('vault_id');

create index media_object_sync_idx on public.media_object (vault_id, updated_at, id);
create index media_object_purge_idx on public.media_object (purge_after)
  where purge_after is not null;

create table public.item_media (
  id        uuid primary key default gen_random_uuid(),
  vault_id  uuid not null references public.vault (id) on delete cascade,
  item_id   uuid not null references public.item (id) on delete cascade,
  media_id  uuid not null references public.media_object (id) on delete restrict,
  ordinal   integer not null default 0 check (ordinal >= 0),
  updated_at timestamptz not null,
  unique (item_id, media_id),
  unique (item_id, ordinal)
);

create trigger t_item_media_touch
  before insert or update on public.item_media
  for each row execute function app.touch('vault_id');

create index item_media_sync_idx  on public.item_media (vault_id, updated_at, id);
create index item_media_media_idx on public.item_media (media_id);

-- ---------------------------------------------------------------------------
-- 10. Relationship (FEATURES.md §2 P3)
--
-- CORRECTION 3.1: 'blocked' appeared in both kind and state — two columns that
-- can disagree about the most safety-critical fact in the model, with silent
-- drift. relationship_kind has exactly two values; blocked is a state.
-- ---------------------------------------------------------------------------

create table public.relationship (
  id                             uuid primary key default gen_random_uuid(),
  vault_id                       uuid not null references public.vault (id) on delete cascade,
  person_id                      uuid not null references public.person (id) on delete restrict,
  kind                           public.relationship_kind not null default 'contributor',
  state                          public.relationship_state not null default 'active',
  -- Empty in v1; the trusted circle fills this at Stage 2 (FEATURES.md §4.7).
  permissions                    text[] not null default '{}'::text[],
  -- Per-person, for bereavement and estrangement (IDEA.md §6.2).
  surfaceable_unprompted_default boolean not null default true,
  blocked_at                     timestamptz,
  created_at                     timestamptz not null default clock_timestamp(),
  updated_at                     timestamptz not null,
  unique (vault_id, person_id),
  constraint relationship_blocked_at_shape check ((state = 'blocked') = (blocked_at is not null))
);

create trigger t_relationship_touch
  before insert or update on public.relationship
  for each row execute function app.touch('vault_id');

create index relationship_sync_idx   on public.relationship (vault_id, updated_at, id);
create index relationship_person_idx on public.relationship (person_id);

-- A person row carries no commit-ordered stamp, so a client cursor could skip a
-- renamed contributor. Instead, a person edit re-stamps every relationship that
-- references them; the relationship row IS commit-ordered, and re-appearing in
-- the delta is the client's signal to re-fetch the person by id.
create function app.restamp_person_relationships()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  update public.relationship set updated_at = updated_at where person_id = new.id;
  return null;
end;
$$;

create trigger t_person_restamp
  after update of display_name, locale, timezone on public.person
  for each row execute function app.restamp_person_relationships();

-- ---------------------------------------------------------------------------
-- 11. SurfacingRule + SurfacingWeight (FEATURES.md §2 P2 — the layer that
--     carries the product to Stage 3 without a rebuild)
-- ---------------------------------------------------------------------------

create table public.surfacing_rule (
  id                uuid primary key default gen_random_uuid(),
  vault_id          uuid not null references public.vault (id) on delete cascade,
  channel           public.surfacing_channel not null,
  enabled           boolean not null default true,
  -- { "types": [...], "people": [uuid...], "date_ranges": [{from,to}...] }
  filter            jsonb not null default '{}'::jsonb
                      check (jsonb_typeof(filter) = 'object'),
  quiet_hours_start time,
  quiet_hours_end   time,
  blackout_dates    jsonb not null default '[]'::jsonb
                      check (app.blackout_dates_valid(blackout_dates)),
  created_at        timestamptz not null default clock_timestamp(),
  updated_at        timestamptz not null,
  unique (vault_id, channel),
  constraint surfacing_quiet_hours_shape check (
    (quiet_hours_start is null) = (quiet_hours_end is null))
);

-- CORRECTION 3.1: weight_by_type cannot express §1.1's own goal — a friend's
-- note and the owner's note to self are the same type and must not weigh the
-- same. The key is (authored_by_owner, type), and it is a primary key here
-- rather than a jsonb convention so it cannot drift back.
create table public.surfacing_weight (
  id                uuid primary key default gen_random_uuid(),
  vault_id          uuid not null references public.vault (id) on delete cascade,
  rule_id           uuid not null references public.surfacing_rule (id) on delete cascade,
  authored_by_owner boolean not null,
  type              public.item_type not null,
  weight            numeric(6,3) not null default 1.000 check (weight >= 0),
  updated_at        timestamptz not null,
  unique (rule_id, authored_by_owner, type)
);

comment on table public.surfacing_weight is
  'Weights key on (authored_by_owner, type), never on type alone '
  '(FEATURES.md §3.1). Others'' appreciation must be able to outrank the '
  'owner''s own material of the same type in anything shown unprompted.';

create trigger t_surfacing_rule_touch
  before insert or update on public.surfacing_rule
  for each row execute function app.touch('vault_id');

create trigger t_surfacing_weight_touch
  before insert or update on public.surfacing_weight
  for each row execute function app.touch('vault_id');

create index surfacing_rule_sync_idx   on public.surfacing_rule (vault_id, updated_at, id);
create index surfacing_weight_sync_idx on public.surfacing_weight (vault_id, updated_at, id);
create index surfacing_weight_rule_idx on public.surfacing_weight (rule_id);

-- ---------------------------------------------------------------------------
-- 12. SurfacingEvent
--
-- item_id only — never any message content, not even here (FEATURES.md §3,
-- TECH.md §6). Written offline, so pushes must be replay-safe: client_event_id
-- is unique per vault.
-- ---------------------------------------------------------------------------

create table public.surfacing_event (
  id              uuid primary key default gen_random_uuid(),
  vault_id        uuid not null references public.vault (id) on delete cascade,
  item_id         uuid references public.item (id) on delete set null,
  channel         public.surfacing_channel not null,
  outcome         text not null default 'shown'
                    check (outcome in ('shown', 'opened', 'dismissed')),
  occurred_at     timestamptz not null default clock_timestamp(),
  client_event_id uuid not null,
  updated_at      timestamptz not null,
  unique (vault_id, client_event_id)
);

create trigger t_surfacing_event_touch
  before insert or update on public.surfacing_event
  for each row execute function app.touch('vault_id');

create index surfacing_event_sync_idx on public.surfacing_event (vault_id, updated_at, id);

-- ---------------------------------------------------------------------------
-- 13. Tombstone
--
-- TECH.md §5.2: archive and hide are NOT tombstones — they are state changes on
-- a live row, and an archived item is still readable, exportable and printable.
-- Tombstones exist only for REAL removal: a blocked contributor's items, a
-- rejected message, an owner's deletion, an author revocation, legal erasure.
-- A tombstone carries no content.
-- ---------------------------------------------------------------------------

create table public.tombstone (
  id         uuid primary key default gen_random_uuid(),
  vault_id   uuid not null references public.vault (id) on delete cascade,
  entity     text not null check (entity in (
               'item', 'media_object', 'item_media', 'relationship',
               'collection', 'surfacing_rule', 'surfacing_weight', 'surfacing_event')),
  entity_id  uuid not null,
  reason     public.tombstone_reason not null,
  deleted_at timestamptz not null default clock_timestamp(),
  updated_at timestamptz not null,
  unique (vault_id, entity, entity_id)
);

create trigger t_tombstone_touch
  before insert or update on public.tombstone
  for each row execute function app.touch('vault_id');

create index tombstone_sync_idx on public.tombstone (vault_id, updated_at, id);
