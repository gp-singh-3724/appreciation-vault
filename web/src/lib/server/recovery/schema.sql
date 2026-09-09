-- ============================================================================
-- Account recovery and vault handover — the database half.
--
-- THIS FILE IS NOT A MIGRATION AND IS NOT APPLIED BY `supabase db reset`.
--
-- It is the migration this feature requires, written out in full so it can be
-- lifted verbatim into `supabase/migrations/` by whoever owns that directory,
-- under the next free number — 0006 was taken by envelope encryption while this
-- was being written, so 0007 unless something else lands first. The web app
-- already calls every function defined here; until the migration lands,
-- PostgREST answers PGRST202 and the routes under /o/account say so in plain
-- words rather than throwing.
--
-- The same convention is already used in this codebase: see the REQUIRED
-- MIGRATION block in `web/src/routes/o/_server/data.ts`, which is how
-- `create_collection` reached 0005.
--
-- VERIFICATION. Every statement below was applied to a scratch PostgreSQL 17.6
-- database on the local Supabase cluster, on top of a restore of migrations
-- 0001-0005, and the four RPCs were exercised end to end: issuing a code,
-- rotating it, redeeming it into a second account, refusing a redemption from
-- an account that already has content, and claiming a never-signed-in
-- recipient's vault. What was NOT verified: behaviour under PostgREST with a
-- real GoTrue JWT, since that needs a signed token rather than a set_config.
--
-- ── Why this exists (TECH.md §7, point 2) ───────────────────────────────────
--
--   "Support — and it is the worst kind. Someone locked out of a vault
--    containing messages from a person who has died is not a normal ticket.
--    Account recovery deserves real design attention, well before it is
--    needed."
--
-- ── The design, in one paragraph ────────────────────────────────────────────
--
-- Identity in this system is a three-link chain: `auth.users` (GoTrue) →
-- `person.auth_user_id` → `vault.owner_person_id`. Every recovery problem in
-- the product is the SAME problem — the middle link is pointing at the wrong
-- auth user, or at none. A person who lost their mailbox has a person row
-- bound to an auth user they can no longer reach. A recipient who never signed
-- in has a person row bound to nothing at all (FEATURES.md §3: "A Person may
-- exist with no account"). So there is one operation, `app.adopt_person`, and
-- two ways to earn the right to call it: a recovery code the owner saved, or a
-- claim code the organizer handed over. Two doors, one room.
--
-- ── Why redemption does NOT need service_role, anon, or the GoTrue admin API ─
--
-- This is the part worth reading twice, because the obvious design is worse.
--
-- The obvious design makes the recovery code a credential: you type it while
-- signed out and it logs you in. That forces an RPC executable by `anon`
-- (0003 is emphatic that the three functions granted to anon "are the complete
-- unauthenticated surface of this database"), or a service-role key in the edge
-- worker, which `web/src/routes/o/_server/config.ts` forbids outright.
--
-- Neither is necessary. The code does not have to BE the session; it only has
-- to prove which person you are. So:
--
--   1. The person signs in normally, with a magic link, to ANY mailbox they
--      control today. That gives them a fresh, empty account.
--   2. Signed in as that new account, they redeem the code.
--   3. `app.adopt_person` moves their old person row onto the new auth user
--      and releases the empty one the sign-in just created.
--
-- Everything is `authenticated`. No new unauthenticated surface, no service
-- role in the web app, no GoTrue admin call. The mailbox is transport for a
-- session; the code is the proof of ownership. That is what makes the two
-- factors genuinely independent — losing the mailbox costs you nothing if you
-- kept the code, and losing the code costs you nothing if you kept the mailbox.
--
-- ── What this deliberately does NOT do ──────────────────────────────────────
--
-- It does not merge two vaults. If the redeeming account already holds
-- content, the operation refuses with `account_not_empty` and tells the person
-- what to do. Merging two histories silently is destructive and irreversible,
-- and this product's whole promise is that nothing is lost. A refusal is a
-- support ticket; a silent merge is a support catastrophe.
--
-- It does not store a hint, a label, a "last four", or anything else derived
-- from a code. A hint is a search key.
--
-- It does not put anything a person wrote anywhere near these tables.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Tables
--
-- NOTE: none of these carry `vault_id`, and that is deliberate. `sync_pull`
-- (0003) streams vault-scoped tables to clients and `export_vault` is built
-- from it, so a vault-scoped recovery table would put code hashes into every
-- client's local database and into every export the owner downloads. These are
-- server-side only, forever.
-- ---------------------------------------------------------------------------

create table if not exists public.recovery_code (
  id           uuid primary key default gen_random_uuid(),
  person_id    uuid not null references public.person (id) on delete cascade,
  -- sha256 of the NORMALISED code. The code itself is minted in the web server
  -- and never reaches the database — not as a parameter, not in a query log,
  -- not in a `RAISE`. Only 32 bytes of hash cross the wire.
  code_hash    bytea not null unique check (octet_length(code_hash) = 32),
  issued_at    timestamptz not null default clock_timestamp(),
  redeemed_at  timestamptz,
  revoked_at   timestamptz,
  updated_at   timestamptz not null default clock_timestamp()
);

-- Exactly one live code per person. Issuing a new one revokes the old, so the
-- code written on the piece of paper in a drawer is always either THE code or
-- plainly dead — never one of several, which is how people end up trying four
-- codes at the worst possible moment.
create unique index if not exists recovery_code_one_live_per_person
  on public.recovery_code (person_id)
  where redeemed_at is null and revoked_at is null;

comment on table public.recovery_code is
  'Account recovery second factor (TECH.md §7). Server-side only: no vault_id, '
  'so it can never reach sync_pull or export_vault. No RLS policies and no '
  'GRANTs — reachable exclusively through the SECURITY DEFINER functions below.';

create table if not exists public.vault_claim (
  id          uuid primary key default gen_random_uuid(),
  -- The person the vault belongs to — typically one with auth_user_id IS NULL,
  -- created by create_collection for a recipient who has never signed in.
  person_id   uuid not null references public.person (id) on delete cascade,
  vault_id    uuid not null references public.vault (id) on delete cascade,
  code_hash   bytea not null unique check (octet_length(code_hash) = 32),
  -- Who handed it over. Kept so a disputed handover has an answer.
  issued_by   uuid not null references public.person (id) on delete restrict,
  expires_at  timestamptz,
  claimed_at  timestamptz,
  revoked_at  timestamptz,
  created_at  timestamptz not null default clock_timestamp(),
  updated_at  timestamptz not null default clock_timestamp()
);

create unique index if not exists vault_claim_one_live_per_vault
  on public.vault_claim (vault_id)
  where claimed_at is null and revoked_at is null;

comment on table public.vault_claim is
  'A recipient''s way into a vault that was created for them before they had '
  'an account (FEATURES.md §3, STRATEGY.md §4). Minted by the organizer, '
  'redeemed once, then dead.';

-- Every adoption, recorded. An account-takeover path with no audit trail is
-- not a recovery feature, it is a vulnerability with a friendly name.
--
-- IDs and a reason. No email address, no display name, no message content —
-- the same rule app.scheduled_jobs.payload enforces (TECH.md §6).
create table if not exists public.recovery_event (
  id                uuid primary key default gen_random_uuid(),
  person_id         uuid not null references public.person (id) on delete cascade,
  kind              text not null check (kind in (
                      'code_issued', 'code_revoked', 'code_redeemed',
                      'claim_issued', 'claim_revoked', 'claim_redeemed')),
  -- The auth user that performed it. NOT the email, which is in GoTrue and
  -- has no business being duplicated here.
  actor_auth_user_id uuid,
  -- The auth user that was displaced, when one was. This is the row support
  -- reads when somebody says "I did not do that".
  prior_auth_user_id uuid,
  -- The emptied person row this adoption RELEASED — detached from its auth user
  -- and left in place rather than deleted (see app.adopt_person). Recorded so
  -- that "which rows are safely sweepable" is a fact in a table rather than a
  -- guess from shape: a recipient who has never signed in also has a null
  -- auth_user_id and a vault, and that vault is waiting for them.
  --
  -- ON DELETE SET NULL, not CASCADE: sweeping the released row must never take
  -- the audit trail of the recovery with it.
  released_person_id uuid references public.person (id) on delete set null,
  occurred_at       timestamptz not null default clock_timestamp()
);

-- `create table if not exists` above is a no-op against a database that already
-- has the table, so the column is added separately and idempotently.
alter table public.recovery_event
  add column if not exists released_person_id uuid references public.person (id) on delete set null;

create index if not exists recovery_event_person_idx
  on public.recovery_event (person_id, occurred_at desc);

alter table public.recovery_code  enable row level security;
alter table public.vault_claim    enable row level security;
alter table public.recovery_event enable row level security;

-- No policies at all, on purpose. RLS with zero policies denies everything, so
-- these tables are unreachable through PostgREST even if a GRANT is added by
-- accident later. The SECURITY DEFINER functions below are the only door.
revoke all on public.recovery_code  from public, anon, authenticated;
revoke all on public.vault_claim    from public, anon, authenticated;
revoke all on public.recovery_event from public, anon, authenticated;

grant all on public.recovery_code  to service_role;
grant all on public.vault_claim    to service_role;
grant all on public.recovery_event to service_role;

-- ---------------------------------------------------------------------------
-- 2. app.adopt_person — the one operation
--
-- Binds `p_target_person` to the CALLER's auth user, releasing the empty person
-- and vault that signing in just created for them. Releasing, not deleting:
-- every vault-scoped foreign key in this schema is ON DELETE CASCADE, so a
-- delete here is only ever one forgotten table away from destroying content.
--
-- Refuses, with a machine-readable reason, when:
--
--   not_signed_in        there is no auth.uid()
--   already_yours        the target is already this account (a replayed form)
--   claimed_by_other     the target belongs to a different live auth user,
--                        and this caller is not allowed to displace it
--   account_not_empty    the caller's current account holds content
--
-- `account_not_empty` is the interesting one. It is not a technical limitation
-- — two vaults could be merged — it is a refusal. See the header.
--
-- ── p_may_displace, and why the two doors are not the same ──────────────────
--
-- FOUND BY RUNNING IT. The first version of this function refused whenever the
-- target already had an auth user, which is defensible for a handover and
-- WRONG for a recovery — because the entire recovery case is "my person row
-- points at a mailbox I can no longer reach". `auth_user_id` is not null in
-- that case; it is exactly the thing that has to move. Refusing it made the
-- recovery code useless for the only situation it exists for.
--
-- So displacement is a parameter, and the two callers differ:
--
--   redeem_recovery_code  may displace. The caller proved possession of a
--                         128-bit secret that only the owner was ever given.
--                         The displaced auth user is written into
--                         recovery_event.prior_auth_user_id.
--   claim_vault           may NOT. A claim code is minted by an ORGANIZER, and
--                         an organizer must never be able to take a vault away
--                         from a recipient who has since signed in — even by a
--                         race between create_vault_claim's check and the
--                         redemption.
-- ---------------------------------------------------------------------------
create or replace function app.adopt_person(
  p_target_person uuid,
  p_kind          text,
  p_may_displace  boolean)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_auth          uuid := (select auth.uid());
  v_caller_person uuid;
  v_caller_vault  uuid;
  v_prior_auth    uuid;
  v_vault         uuid;
  v_ref           record;
  v_hit           boolean;
begin
  if v_auth is null then
    return jsonb_build_object('ok', false, 'reason', 'not_signed_in');
  end if;

  select p.auth_user_id into v_prior_auth
    from public.person p where p.id = p_target_person for update;
  if not found then
    return jsonb_build_object('ok', false, 'reason', 'no_such_person');
  end if;

  select v.id into v_vault
    from public.vault v where v.owner_person_id = p_target_person;

  if v_prior_auth = v_auth then
    return jsonb_build_object('ok', true, 'reason', 'already_yours',
                              'person_id', p_target_person, 'vault_id', v_vault);
  end if;

  -- A handover must never take a vault away from somebody who is still using
  -- it; that case is a human conversation, not an RPC. A recovery may, because
  -- the caller holds the code the owner saved.
  if v_prior_auth is not null and not p_may_displace then
    return jsonb_build_object('ok', false, 'reason', 'claimed_by_other');
  end if;

  select p.id into v_caller_person
    from public.person p where p.auth_user_id = v_auth;

  if v_caller_person is not null then
    select v.id into v_caller_vault
      from public.vault v where v.owner_person_id = v_caller_person;

    -- ── "Empty", read out of the catalogue rather than out of memory ───────
    --
    -- FOUND BY RUNNING IT, on a scratch database carrying 0001-0006 plus this
    -- file: an account whose vault held one `media_object` row and nothing
    -- else was accepted as empty, redemption returned `adopted`, and the
    -- photograph was gone. The hand-written list that used to live here
    -- omitted media_object, and the comment above it claimed every reference
    -- checked was ON DELETE RESTRICT, so "the DELETE would raise anyway".
    --
    -- That claim was FALSE, and it was the load-bearing one. `public.vault` is
    -- referenced by item, media_object, item_media, relationship,
    -- surfacing_rule, surfacing_weight, surfacing_event, tombstone,
    -- collection.recipient_vault_id and app.vault_key, and every one of those
    -- is ON DELETE CASCADE (confdeltype = 'c'). Only the person-referencing
    -- foreign keys are RESTRICT. So any table the list forgot was deleted
    -- silently rather than refused — inside the one operation whose entire
    -- premise is that nothing is lost. media_object is reachable with no item
    -- at all: 0002_rls.sql grants the owner a direct INSERT policy on it.
    --
    -- Two changes, and the second matters more than the first:
    --
    --   1. The check is GENERATED from pg_constraint, so a table added next
    --      year is covered the day its foreign key is written. There is no
    --      list left to forget.
    --   2. Nothing is deleted at all. See below.
    --
    -- Scope: children in `public` only. `app.vault_key` also cascades off the
    -- vault, but a data key for a vault with no items protects nothing, and
    -- refusing a recovery because a key had been provisioned would break the
    -- flow for a reason no owner could act on. Nothing is deleted now anyway,
    -- so that row simply stays where it is.
    for v_ref in
      select n.nspname as sch, c.relname as tbl, a.attname as col,
             pc.relname as parent
        from pg_constraint con
        join pg_class     c  on c.oid  = con.conrelid
        join pg_namespace n  on n.oid  = c.relnamespace
        join pg_class     pc on pc.oid = con.confrelid
        join pg_namespace pn on pn.oid = pc.relnamespace
        join pg_attribute a  on a.attrelid = c.oid and a.attnum = con.conkey[1]
       where con.contype = 'f'
         and pn.nspname  = 'public'
         and pc.relname in ('vault', 'person')
         and n.nspname   = 'public'
         and cardinality(con.conkey) = 1
         -- ON DELETE SET NULL loses a pointer, never a row. Kept explicit so
         -- that adding such a reference inside `public` later cannot start
         -- refusing recoveries over a row that would survive regardless.
         and con.confdeltype <> 'n'
         -- This file's own three tables, and nothing else, are excluded — they
         -- are bookkeeping ABOUT a person, never anything a person wrote (see
         -- the header: "It does not put anything a person wrote anywhere near
         -- these tables"). Without this, somebody who issued a recovery code
         -- on their fresh account before realising they should have redeemed
         -- their old one would be told `account_not_empty` forever: revoking a
         -- code marks it revoked, it does not remove the row.
         and c.relname not in ('recovery_code', 'recovery_event', 'vault_claim')
       order by 1, 2, 3
    loop
      if v_ref.parent = 'vault' then
        execute format(
          'select exists (select 1 from %I.%I t where t.%I = $1)',
          v_ref.sch, v_ref.tbl, v_ref.col)
          into v_hit using v_caller_vault;
      elsif v_ref.tbl = 'vault' then
        -- `vault.owner_person_id` is the caller's own vault pointing at the
        -- caller's own person. That is the pair being released, not content.
        execute format(
          'select exists (select 1 from %I.%I t
                           where t.%I = $1 and t.id is distinct from $2)',
          v_ref.sch, v_ref.tbl, v_ref.col)
          into v_hit using v_caller_person, v_caller_vault;
      else
        execute format(
          'select exists (select 1 from %I.%I t where t.%I = $1)',
          v_ref.sch, v_ref.tbl, v_ref.col)
          into v_hit using v_caller_person;
      end if;

      if v_hit then
        return jsonb_build_object('ok', false, 'reason', 'account_not_empty');
      end if;
    end loop;

    -- ── Detach, and delete NOTHING ────────────────────────────────────────
    --
    -- `person.auth_user_id` is UNIQUE, so the target cannot take this auth user
    -- while the caller's row still holds it. The detach ALONE satisfies that
    -- constraint. The two DELETEs that used to follow bought nothing and risked
    -- everything: they were one forgotten table away from cascading a
    -- photograph out of existence, and a check like the one above cannot be
    -- audited by reading it — it has to be run.
    --
    -- What is left behind is one person row with no auth user and one empty
    -- vault. It is unreachable — app.current_person_id() matches on
    -- auth_user_id, which is now null — referenced by nothing, and holding
    -- nothing. `released_person_id` in the result names it, so an operator can
    -- sweep it up on a quiet afternoon rather than a bad one. RUNBOOK §6.4.
    update public.person set auth_user_id = null where id = v_caller_person;
  end if;

  update public.person set auth_user_id = v_auth where id = p_target_person;

  insert into public.recovery_event (person_id, kind, actor_auth_user_id,
                                    prior_auth_user_id, released_person_id)
  values (p_target_person, p_kind, v_auth, v_prior_auth, v_caller_person);

  return jsonb_build_object('ok', true, 'reason', 'adopted',
                            'person_id', p_target_person, 'vault_id', v_vault,
                            -- The emptied row this call released, if there was
                            -- one. Released, not deleted; see above.
                            'released_person_id', v_caller_person);
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. The recovery code
-- ---------------------------------------------------------------------------

-- Issuing revokes whatever came before it, in one transaction, so there is
-- never a window with two live codes and never one with none.
create or replace function public.issue_recovery_code(p_code_hash bytea)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_person uuid := app.current_person_id();
  v_id     uuid;
begin
  if v_person is null then
    raise exception 'no person row for the caller' using errcode = '42501';
  end if;
  if octet_length(p_code_hash) <> 32 then
    raise exception 'code hash must be 32 bytes' using errcode = '22023';
  end if;

  update public.recovery_code
     set revoked_at = clock_timestamp(), updated_at = clock_timestamp()
   where person_id = v_person and redeemed_at is null and revoked_at is null;

  insert into public.recovery_code (person_id, code_hash)
  values (v_person, p_code_hash)
  returning id into v_id;

  insert into public.recovery_event (person_id, kind, actor_auth_user_id)
  values (v_person, 'code_issued', (select auth.uid()));

  return jsonb_build_object('ok', true, 'issued_at', clock_timestamp());
end;
$$;

create or replace function public.revoke_recovery_code()
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_person uuid := app.current_person_id();
  v_n      integer;
begin
  if v_person is null then
    raise exception 'no person row for the caller' using errcode = '42501';
  end if;

  update public.recovery_code
     set revoked_at = clock_timestamp(), updated_at = clock_timestamp()
   where person_id = v_person and redeemed_at is null and revoked_at is null;
  get diagnostics v_n = row_count;

  if v_n > 0 then
    insert into public.recovery_event (person_id, kind, actor_auth_user_id)
    values (v_person, 'code_revoked', (select auth.uid()));
  end if;

  return jsonb_build_object('ok', true, 'revoked', v_n);
end;
$$;

-- Redeemed by an ALREADY SIGNED-IN caller — see the header for why that is the
-- whole trick. The lookup is by hash, so a wrong code and an unknown code are
-- the same answer and neither reveals whether an account exists.
create or replace function public.redeem_recovery_code(p_code_hash bytea)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_code   public.recovery_code%rowtype;
  v_result jsonb;
begin
  select * into v_code
    from public.recovery_code
   where code_hash = p_code_hash
     and redeemed_at is null
     and revoked_at is null
   for update;

  if not found then
    -- Deliberately identical to every other failure: no enumeration, and no
    -- distinction between "wrong", "already used" and "revoked".
    return jsonb_build_object('ok', false, 'reason', 'no_such_code');
  end if;

  -- may_displace: this is the lost-mailbox case, and the whole point.
  v_result := app.adopt_person(v_code.person_id, 'code_redeemed', true);

  -- The code is spent only if it actually moved the account. A refusal for
  -- `account_not_empty` must leave the code usable, or a person who tried from
  -- the wrong browser has just destroyed their only way back in.
  if (v_result ->> 'ok')::boolean and (v_result ->> 'reason') = 'adopted' then
    update public.recovery_code
       set redeemed_at = clock_timestamp(), updated_at = clock_timestamp()
     where id = v_code.id;
  end if;

  return v_result;
end;
$$;

-- What the account actually has, as facts, for a UI that has to state plainly
-- what each factor can and cannot recover. SECURITY DEFINER because
-- `auth.users` is not readable by `authenticated` and `person.auth_user_id` is
-- not in the SELECT grant of 0002.
create or replace function public.recovery_factors()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_person uuid := app.current_person_id();
  v_auth   uuid := (select auth.uid());
  v_email  text;
  v_conf   timestamptz;
  v_code   public.recovery_code%rowtype;
  v_vault  uuid;
begin
  if v_person is null then
    return jsonb_build_object('ok', false, 'reason', 'no_person');
  end if;

  select u.email, u.email_confirmed_at into v_email, v_conf
    from auth.users u where u.id = v_auth;

  select * into v_code
    from public.recovery_code
   where person_id = v_person and redeemed_at is null and revoked_at is null;

  select v.id into v_vault from public.vault v where v.owner_person_id = v_person;

  return jsonb_build_object(
    'ok', true,
    'person_id', v_person,
    'vault_id', v_vault,
    -- Presence, never the address. The UI says "the mailbox you signed in
    -- with", because it does not need to say more and TECH.md §6 keeps
    -- addresses out of anything that might be logged.
    'has_email', v_email is not null,
    'email_confirmed', v_conf is not null,
    'has_recovery_code', v_code.id is not null,
    'code_issued_at', v_code.issued_at);
end;
$$;

-- ---------------------------------------------------------------------------
-- 4. Vault handover
--
-- `create_collection` (0005) mints a person and a vault for a recipient who
-- has no account. Without this, that vault has no door.
-- ---------------------------------------------------------------------------

create or replace function public.create_vault_claim(
  p_collection_id uuid,
  p_code_hash     bytea,
  p_expires_at    timestamptz default null)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_coll   public.collection%rowtype;
  v_issuer uuid := app.current_person_id();
  v_auth   uuid;
begin
  if v_issuer is null then
    raise exception 'no person row for the caller' using errcode = '42501';
  end if;
  if not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;
  if octet_length(p_code_hash) <> 32 then
    raise exception 'code hash must be 32 bytes' using errcode = '22023';
  end if;

  select * into v_coll from public.collection where id = p_collection_id;

  select p.auth_user_id into v_auth
    from public.person p where p.id = v_coll.recipient_person_id;
  if v_auth is not null then
    -- They already have an account. Handing over a claim code now would be an
    -- organizer-initiated takeover of somebody's live vault.
    return jsonb_build_object('ok', false, 'reason', 'already_has_account');
  end if;

  update public.vault_claim
     set revoked_at = clock_timestamp(), updated_at = clock_timestamp()
   where vault_id = v_coll.recipient_vault_id
     and claimed_at is null and revoked_at is null;

  insert into public.vault_claim (person_id, vault_id, code_hash, issued_by, expires_at)
  values (v_coll.recipient_person_id, v_coll.recipient_vault_id,
          p_code_hash, v_issuer, p_expires_at);

  insert into public.recovery_event (person_id, kind, actor_auth_user_id)
  values (v_coll.recipient_person_id, 'claim_issued', (select auth.uid()));

  return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.claim_vault(p_code_hash bytea)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_claim  public.vault_claim%rowtype;
  v_result jsonb;
begin
  select * into v_claim
    from public.vault_claim
   where code_hash = p_code_hash
     and claimed_at is null
     and revoked_at is null
     and (expires_at is null or expires_at > clock_timestamp())
   for update;

  if not found then
    return jsonb_build_object('ok', false, 'reason', 'no_such_code');
  end if;

  -- may_displace is FALSE: an organizer's code must never displace a
  -- recipient who has signed in since the handover was minted.
  v_result := app.adopt_person(v_claim.person_id, 'claim_redeemed', false);

  if (v_result ->> 'ok')::boolean and (v_result ->> 'reason') = 'adopted' then
    update public.vault_claim
       set claimed_at = clock_timestamp(), updated_at = clock_timestamp()
     where id = v_claim.id;
  end if;

  return v_result;
end;
$$;

-- ---------------------------------------------------------------------------
-- 5. Privileges
--
-- Everything is `authenticated`. Nothing here is granted to `anon`: 0003 says
-- the three functions granted to anon "are the complete unauthenticated
-- surface of this database", and this feature is designed so it does not need
-- to be a fourth.
--
-- app.adopt_person is NOT granted to anyone. It is only ever reached through
-- the two SECURITY DEFINER wrappers, each of which has already proved
-- possession of a 128-bit secret.
-- ---------------------------------------------------------------------------
revoke all on function app.adopt_person(uuid, text, boolean) from public, anon, authenticated;

revoke all on function public.issue_recovery_code(bytea)  from public, anon;
revoke all on function public.revoke_recovery_code()      from public, anon;
revoke all on function public.redeem_recovery_code(bytea) from public, anon;
revoke all on function public.recovery_factors()          from public, anon;
revoke all on function public.create_vault_claim(uuid, bytea, timestamptz)
  from public, anon;
revoke all on function public.claim_vault(bytea)          from public, anon;

grant execute on function public.issue_recovery_code(bytea)  to authenticated;
grant execute on function public.revoke_recovery_code()      to authenticated;
grant execute on function public.redeem_recovery_code(bytea) to authenticated;
grant execute on function public.recovery_factors()          to authenticated;
grant execute on function public.create_vault_claim(uuid, bytea, timestamptz)
  to authenticated;
grant execute on function public.claim_vault(bytea)          to authenticated;

grant execute on function app.adopt_person(uuid, text, boolean)          to service_role;
grant execute on function public.issue_recovery_code(bytea)             to service_role;
grant execute on function public.revoke_recovery_code()                 to service_role;
grant execute on function public.redeem_recovery_code(bytea)            to service_role;
grant execute on function public.recovery_factors()                     to service_role;
grant execute on function public.create_vault_claim(uuid, bytea, timestamptz) to service_role;
grant execute on function public.claim_vault(bytea)                     to service_role;
