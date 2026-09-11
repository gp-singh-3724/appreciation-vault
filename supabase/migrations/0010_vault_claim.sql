-- ============================================================================
-- 0010_vault_claim.sql — the recipient's way into the vault that was made for
-- them, and the two doors back into a vault whose owner is locked out.
--
-- Closes the gap docs/RELEASE.md §0 records as unshipped: create_collection
-- (0005) mints a person row and a vault for a recipient who has NO account
-- behind them (FEATURES.md §3: "may exist with no account"). The contributors
-- write into that vault; the reveal shows it on the web; and until this file
-- nothing bound an auth.users row to that person, so the Android app — the
-- actual product — could never sync it. TECH.md §7 point 2 calls the lockout
-- this produces "the worst kind" of support ticket.
--
-- Lifted from web/src/lib/server/recovery/schema.sql, which was written
-- against 0001–0005, and adapted to the schema as 0008 and 0009 left it. The
-- design paragraphs there still hold and are not repeated in full; the parts
-- that changed are marked "CHANGED FROM schema.sql" below so the web can be
-- adjusted precisely.
--
-- ── THE TRUST MODEL — read this before touching anything below ──────────────
--
-- The recipient's proof of possession is THE REVEAL LINK. Nothing else exists
-- that only the recipient would have: they never signed up, they never gave an
-- address, and the organizer is the only person who knows them. So:
--
--   claim  =  sign in (magic link or Google, any mailbox they control today)
--             + present the reveal link's secret
--             → auth.uid() is bound to the recipient's person row.
--
-- One binding, ONCE. `claim_vault` refuses (SQLSTATE AV003) whenever the
-- person row has EVER been adopted — a claim_redeemed or code_redeemed row in
-- recovery_event — and is not bound to the caller right now. "Ever", not
-- "currently": person.auth_user_id is `references auth.users on delete set
-- null` (0001), so an admin, dashboard or GDPR erasure of the recipient's auth
-- user leaves the person row looking exactly as it did before the first claim.
-- If the rule read the binding alone, every reveal link for that person — the
-- spent one and any unspent sibling — would become claim authority again the
-- moment that row was deleted. It does not: the audit trail is the memory,
-- and a vault whose auth user is gone comes back only through the recovery
-- code (§4) or RUNBOOK.md §5.3 (service_role adopt_person, which may
-- displace). tests/06 TEST 25 deletes the bound auth user and proves it.
--
-- That single rule is what stops a leaked reveal link from stealing a vault
-- after the real recipient has it: the link keeps opening the reveal page — it
-- is a read capability on revealed items and always was — but it can no longer
-- move the vault. This is deliberately NOT a displacement: an organizer-minted
-- secret must never be able to take a vault away from a recipient who has
-- signed in, not through a stale link, not through a deleted auth user, and
-- not through a race (the link row and the person row are both locked FOR
-- UPDATE inside the claim).
--
-- What this model protects against:
--   * a reveal link that leaks AFTER the recipient claimed — refused, AV003,
--     and still refused after the recipient's auth user has been deleted.
--   * a contributor link (collection_link) being used to claim — impossible;
--     it is a different table, a different hash, and is never consulted here.
--     A contributor link sits in a WhatsApp group with forty people in it and
--     must never be claim authority.
--   * a claimant reading anything before the bind — claim_vault returns ids
--     only; every read is RLS on person.auth_user_id, which is null until the
--     bind and is the claimant's afterwards. tests/06 asserts "before claim,
--     nothing; after claim, the revealed items; a stranger, still nothing".
--   * a claimant reading a vault they did not claim — the bind is to exactly
--     the person the link names; there is no parameter for which vault.
--   * the claimant's own fresh account being merged away — if the account they
--     signed in with already holds content, the claim refuses (AV004,
--     account_not_empty) and nothing moves. See app.adopt_person.
--
-- What it does NOT protect against, said plainly:
--   * a reveal link that leaks BEFORE the first claim IS claim authority.
--     Whoever signs in first and presents it gets the vault. There is no
--     second factor available for a person who has never touched the product,
--     and inventing one (an SMS, a birthday) would be theatre. Two visible
--     mitigations, neither silent:
--       1. the organizer's collection page shows "claimed by <email>"
--          (collection_claim_status), so a wrong claim is SEEN by the one
--          person who knows who the recipient is; and
--       2. the organizer can revoke a reveal link (revoke_recipient_link,
--          the same semantics as revoke_collection_link) and mint another.
--     A wrong first claim is then a support conversation with an audit trail
--     (recovery_event), and the recovery-code door (§4) is how support moves
--     the vault to the right person — that door MAY displace, because the
--     operator has satisfied themselves; the claim door may not.
--   * a compromised mailbox after the claim. The mailbox is the session; that
--     is GoTrue's boundary, not this file's. The recovery code (§4) exists so
--     that losing the mailbox is survivable, not so that it is harmless.
--   * a recipient whose auth user was deleted and who saved no recovery code.
--     The link will not take them back in (above) — by design, since it would
--     take anyone else in too. That case is RUNBOOK.md §5.3: a human, the
--     organizer vouching, and a logged service_role adopt_person. Note that
--     create_vault_claim reads the binding, not the history, so an organizer
--     CAN mint a handover code for such a person; claim_vault refuses it
--     (AV003) all the same.
--   * an organizer who reads revealed items through the reveal link. The link
--     is a read capability on what has revealed and the organizer minted it;
--     that was equally true of the signed token this replaces. It is NOT
--     widened here: resolve_recipient_link is service_role-only and returns
--     ids, and open_for_export (0006) still gates on revealed_at and audits.
--
-- ── CHANGED FROM schema.sql ─────────────────────────────────────────────────
--
--   1. The claim authority is `public.recipient_link`, hash-stored like
--      collection_link, and it is ALSO the reveal link. schema.sql's
--      `vault_claim` table becomes recipient_link rows with kind='handover'.
--      docs/RELEASE.md §0 already names "a recipient_link row" as the right
--      long-term shape for the reveal link; this is that row. The web's
--      signed HMAC token (web/src/lib/server/reveal/token.ts) is replaced by a
--      secret minted here (create_recipient_link) and resolved here
--      (resolve_recipient_link), so revoking a link is a row update rather
--      than a key rotation that dead-links every recipient at once.
--   2. `claim_vault(p_reveal_token text)` takes the secret, not a hash, and
--      REFUSES WITH SQLSTATEs rather than returning {ok:false}: AV003 already
--      claimed, AV004 the caller's account is not empty, 42501 for every
--      "no such / revoked / expired / not signed in" (one indistinguishable
--      answer, TECH.md §6). Success is still the schema.sql jsonb shape.
--      The handover code is presented through the same function: the web
--      passes normaliseCode(typed) as p_reveal_token and the hash matches,
--      because codeHashHex is sha256(normalised) and so is app.hash_secret.
--   3. redeem_recovery_code / issue_recovery_code / revoke_recovery_code /
--      recovery_factors / create_vault_claim keep schema.sql's signatures and
--      jsonb results EXACTLY, so /o/account, /code, /recover and /handover
--      need no change.
--
-- Conventions are those of 0003: every SECURITY DEFINER function sets
-- search_path = '' and schema-qualifies every reference; nothing granted to
-- anon (tests/03 TEST 12 enforces the class); no secret is ever RAISEd or
-- logged — only its 32-byte hash reaches a row, and the secret parameter is
-- hashed in the first statement that touches it. No message content anywhere
-- near these tables (TECH.md §6).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1. Tables
--
-- None of these carries a sync cursor and none is streamed by sync_pull or
-- export_vault: a client's local database and a downloaded export must never
-- contain a code hash. They are server-side only, for ever.
-- ---------------------------------------------------------------------------

-- The recipient's link: what sits in the path of /r/<secret>, and the claim
-- authority. kind='reveal' is minted server-side (create_recipient_link) and
-- opens the reveal page; kind='handover' is a human-typable code minted in
-- the web (create_vault_claim) and only ever claims. Both claim.
create table public.recipient_link (
  id             uuid primary key default gen_random_uuid(),
  collection_id  uuid not null references public.collection (id) on delete cascade,
  person_id      uuid not null references public.person (id) on delete cascade,
  vault_id       uuid not null references public.vault (id) on delete cascade,
  kind           text not null check (kind in ('reveal', 'handover')),
  -- sha256 of the secret. The secret is never stored (TECH.md §6).
  token_hash     bytea not null unique check (octet_length(token_hash) = 32),
  -- Who minted it. Kept so a disputed claim has an answer.
  issued_by      uuid not null references public.person (id) on delete restrict,
  expires_at     timestamptz,
  revoked_at     timestamptz,
  -- Set when THIS link was the one presented at the successful claim.
  claimed_at     timestamptz,
  created_at     timestamptz not null default clock_timestamp(),
  updated_at     timestamptz not null default clock_timestamp()
);

create index recipient_link_collection_idx on public.recipient_link (collection_id, created_at desc);
create index recipient_link_person_idx     on public.recipient_link (person_id);

create trigger t_recipient_link_touch
  before insert or update on public.recipient_link
  for each row execute function app.touch_plain();

comment on table public.recipient_link is
  'The recipient''s link (/r/<secret>) and the claim authority for the vault '
  'create_collection made for them (0010). Hash only, never the secret. '
  'kind=reveal opens the reveal page and claims; kind=handover only claims.';
comment on column public.recipient_link.token_hash is
  'sha256 of the opaque secret. Withheld from every SELECT grant.';

-- The recovery code: the second factor an owner saves against losing their
-- mailbox. Exactly as schema.sql §1.
create table public.recovery_code (
  id           uuid primary key default gen_random_uuid(),
  person_id    uuid not null references public.person (id) on delete cascade,
  code_hash    bytea not null unique check (octet_length(code_hash) = 32),
  issued_at    timestamptz not null default clock_timestamp(),
  redeemed_at  timestamptz,
  revoked_at   timestamptz,
  updated_at   timestamptz not null default clock_timestamp()
);

-- Exactly one live code per person: the code on the paper in the drawer is
-- either THE code or plainly dead, never one of several.
create unique index recovery_code_one_live_per_person
  on public.recovery_code (person_id)
  where redeemed_at is null and revoked_at is null;

comment on table public.recovery_code is
  'Account recovery second factor (TECH.md §7). Server-side only: no vault_id, '
  'so it can never reach sync_pull or export_vault. No policies and no GRANTs '
  'for anon/authenticated — reachable only through the SECURITY DEFINER '
  'functions of 0010.';

-- Every binding change, recorded. Ids and a kind — no address, no name, no
-- content (TECH.md §6).
create table public.recovery_event (
  id                 uuid primary key default gen_random_uuid(),
  person_id          uuid not null references public.person (id) on delete cascade,
  kind               text not null check (kind in (
                       'code_issued', 'code_revoked', 'code_redeemed',
                       'link_issued', 'link_revoked', 'claim_redeemed')),
  actor_auth_user_id uuid,
  -- The auth user that was displaced, when one was. The row support reads
  -- when somebody says "I did not do that".
  prior_auth_user_id uuid,
  -- The emptied person row this adoption RELEASED (detached, never deleted;
  -- see app.adopt_person). ON DELETE SET NULL: sweeping the released row must
  -- never take the audit trail with it. RUNBOOK.md §6.4 sweeps by this.
  released_person_id uuid references public.person (id) on delete set null,
  -- Which recipient_link was minted / revoked / presented, when one was.
  link_id            uuid references public.recipient_link (id) on delete set null,
  occurred_at        timestamptz not null default clock_timestamp()
);

create index recovery_event_person_idx on public.recovery_event (person_id, occurred_at desc);

comment on table public.recovery_event is
  'Audit of every claim, recovery and link event (0010). Identifiers only.';

-- ---------------------------------------------------------------------------
-- §2. RLS and GRANTs
--
-- recovery_code and recovery_event: RLS on, ZERO policies, ZERO grants to
-- anon/authenticated. With no policy RLS denies everything, so a stray future
-- GRANT still exposes nothing. The definer functions below are the only door.
--
-- recipient_link is different: like collection_link (0002 §5) the organizer
-- may list their own links to see which are live and revoke one — the row,
-- never the hash. token_hash, person_id and vault_id are not in the grant.
-- ---------------------------------------------------------------------------

alter table public.recipient_link enable row level security;
alter table public.recovery_code  enable row level security;
alter table public.recovery_event enable row level security;

revoke all on public.recipient_link from public, anon, authenticated;
revoke all on public.recovery_code  from public, anon, authenticated;
revoke all on public.recovery_event from public, anon, authenticated;

create policy recipient_link_select_organizer on public.recipient_link
  for select to authenticated
  using (app.organizes_collection(collection_id));

grant select (id, collection_id, kind, expires_at, revoked_at, claimed_at,
              created_at, updated_at)
  on public.recipient_link to authenticated;

grant all on public.recipient_link to service_role;
grant all on public.recovery_code  to service_role;
grant all on public.recovery_event to service_role;

-- ---------------------------------------------------------------------------
-- §3. app.adopt_person — the one operation
--
-- Binds `p_target_person` to the CALLER's auth user, releasing the empty
-- person row and vault that signing in created for them. Releasing, never
-- deleting: every vault-scoped foreign key is ON DELETE CASCADE, and a delete
-- here is one forgotten table away from destroying content.
--
-- Returns {ok, reason, ...}; the reasons are schema.sql's:
--   not_signed_in, no_such_person, already_yours (a replayed form),
--   claimed_by_other (target bound to another live auth user and this caller
--   may not displace), account_not_empty (the caller's account holds content).
--
-- p_may_displace is the difference between the two doors (schema.sql §2):
--   redeem_recovery_code  TRUE  — the caller proved a 120-bit secret only the
--                                 owner was given; the displaced auth user is
--                                 written to prior_auth_user_id.
--   claim_vault           FALSE — an organizer-minted link must never take a
--                                 vault away from a recipient who signed in.
--
-- "Empty" is read out of pg_constraint, not out of a list: every single-column
-- foreign key in `public` that points at vault or person, except this file's
-- own bookkeeping tables. A table added next year is covered the day its key
-- is written. schema.sql §2 records the photo that a hand-written list lost.
-- ---------------------------------------------------------------------------
create function app.adopt_person(
  p_target_person uuid,
  p_kind          text,
  p_may_displace  boolean,
  p_link_id       uuid default null)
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

  if v_prior_auth is not null and not p_may_displace then
    return jsonb_build_object('ok', false, 'reason', 'claimed_by_other');
  end if;

  select p.id into v_caller_person
    from public.person p where p.auth_user_id = v_auth;

  if v_caller_person is not null then
    select v.id into v_caller_vault
      from public.vault v where v.owner_person_id = v_caller_person;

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
         -- ON DELETE SET NULL loses a pointer, never a row.
         and con.confdeltype <> 'n'
         -- This file's own bookkeeping, and nothing else: rows ABOUT a person,
         -- never anything a person wrote. Without this an unspent recovery
         -- code on the caller's fresh account would refuse them for ever.
         and c.relname not in ('recovery_code', 'recovery_event', 'recipient_link')
       order by 1, 2, 3
    loop
      if v_ref.parent = 'vault' then
        execute format(
          'select exists (select 1 from %I.%I t where t.%I = $1)',
          v_ref.sch, v_ref.tbl, v_ref.col)
          into v_hit using v_caller_vault;
      elsif v_ref.tbl = 'vault' then
        -- The caller's own vault pointing at the caller's own person is the
        -- pair being released, not content.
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

    -- Detach, and delete NOTHING. person.auth_user_id is UNIQUE, so the
    -- target cannot take this auth user while the caller's row holds it; the
    -- detach alone satisfies that. What is left is one person row with no
    -- auth user and one empty vault, unreachable and referenced by nothing;
    -- released_person_id names it for RUNBOOK.md §6.4.
    update public.person set auth_user_id = null where id = v_caller_person;
  end if;

  update public.person set auth_user_id = v_auth where id = p_target_person;

  insert into public.recovery_event (person_id, kind, actor_auth_user_id,
                                    prior_auth_user_id, released_person_id, link_id)
  values (p_target_person, p_kind, v_auth, v_prior_auth, v_caller_person, p_link_id);

  return jsonb_build_object('ok', true, 'reason', 'adopted',
                            'person_id', p_target_person, 'vault_id', v_vault,
                            'released_person_id', v_caller_person);
end;
$$;

comment on function app.adopt_person(uuid, text, boolean, uuid) is
  'Binds a person row to the caller''s auth user, releasing (never deleting) '
  'the empty row sign-in created. Reached only through redeem_recovery_code '
  '(may displace) and claim_vault (may not). RUNBOOK.md §5.3 calls it directly '
  'as service_role for the deliberate, logged repair.';

-- ---------------------------------------------------------------------------
-- §4. The recovery code — exactly schema.sql §3
-- ---------------------------------------------------------------------------

create function public.issue_recovery_code(p_code_hash bytea)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_person uuid := app.current_person_id();
begin
  if v_person is null then
    raise exception 'no person row for the caller' using errcode = '42501';
  end if;
  if p_code_hash is null or octet_length(p_code_hash) <> 32 then
    raise exception 'code hash must be 32 bytes' using errcode = '22023';
  end if;

  -- Issuing revokes whatever came before it, in one transaction: never two
  -- live codes, never none.
  update public.recovery_code
     set revoked_at = clock_timestamp(), updated_at = clock_timestamp()
   where person_id = v_person and redeemed_at is null and revoked_at is null;

  insert into public.recovery_code (person_id, code_hash)
  values (v_person, p_code_hash);

  insert into public.recovery_event (person_id, kind, actor_auth_user_id)
  values (v_person, 'code_issued', (select auth.uid()));

  return jsonb_build_object('ok', true, 'issued_at', clock_timestamp());
end;
$$;

create function public.revoke_recovery_code()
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

-- Redeemed by an ALREADY SIGNED-IN caller (schema.sql's header explains why
-- that is the whole trick: no anon surface, no service role in the web). A
-- wrong, spent and revoked code are one answer: no enumeration.
create function public.redeem_recovery_code(p_code_hash bytea)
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
    return jsonb_build_object('ok', false, 'reason', 'no_such_code');
  end if;

  -- may_displace: this is the lost-mailbox case, and the whole point.
  v_result := app.adopt_person(v_code.person_id, 'code_redeemed', true);

  -- The code is spent only if it actually moved the account. A refusal must
  -- leave it usable, or a person who tried from the wrong browser has just
  -- destroyed their only way back in.
  if (v_result ->> 'ok')::boolean and (v_result ->> 'reason') = 'adopted' then
    update public.recovery_code
       set redeemed_at = clock_timestamp(), updated_at = clock_timestamp()
     where id = v_code.id;
  end if;

  return v_result;
end;
$$;

-- What the account actually has, as facts, for a UI that states plainly what
-- each factor can and cannot recover. Presence of a mailbox, never the
-- address (TECH.md §6). auth.users is read through to_jsonb so the function
-- is indifferent to which GoTrue columns exist (tests/_shim.sql has two).
create function public.recovery_factors()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_person uuid := app.current_person_id();
  v_auth   uuid := (select auth.uid());
  v_user   jsonb;
  v_code   public.recovery_code%rowtype;
  v_vault  uuid;
begin
  if v_person is null then
    return jsonb_build_object('ok', false, 'reason', 'no_person');
  end if;

  select to_jsonb(u) into v_user from auth.users u where u.id = v_auth;

  select * into v_code
    from public.recovery_code
   where person_id = v_person and redeemed_at is null and revoked_at is null;

  select v.id into v_vault from public.vault v where v.owner_person_id = v_person;

  return jsonb_build_object(
    'ok', true,
    'person_id', v_person,
    'vault_id', v_vault,
    'has_email', (v_user ->> 'email') is not null,
    'email_confirmed', (v_user ->> 'email_confirmed_at') is not null,
    'has_recovery_code', v_code.id is not null,
    'code_issued_at', v_code.issued_at);
end;
$$;

-- ---------------------------------------------------------------------------
-- §5. The recipient link — mint, resolve, revoke
-- ---------------------------------------------------------------------------

-- Mints the reveal link. Returns the secret exactly once; only its hash is
-- kept, so a lost link is re-minted, not recovered, and old links keep
-- resolving until they are revoked (TECH.md §7.2, same as collection_link).
-- No expiry by default: a reveal opened three weeks late is still a reveal.
create function public.create_recipient_link(
  p_collection_id uuid,
  p_expires_at    timestamptz default null)
returns table (link_id uuid, secret text)
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_coll   public.collection%rowtype;
  v_issuer uuid := app.current_person_id();
  v_secret text;
begin
  if v_issuer is null or not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;

  select * into v_coll from public.collection where id = p_collection_id;
  if v_coll.state = 'cancelled' then
    raise exception 'collection % is cancelled', p_collection_id using errcode = '22023';
  end if;

  v_secret := app.mint_secret();

  insert into public.recipient_link
    (collection_id, person_id, vault_id, kind, token_hash, issued_by, expires_at)
  values
    (p_collection_id, v_coll.recipient_person_id, v_coll.recipient_vault_id,
     'reveal', app.hash_secret(v_secret), v_issuer, p_expires_at)
  returning id into link_id;

  insert into public.recovery_event (person_id, kind, actor_auth_user_id, link_id)
  values (v_coll.recipient_person_id, 'link_issued', (select auth.uid()), link_id);

  secret := v_secret;
  return next;
end;
$$;

comment on function public.create_recipient_link(uuid, timestamptz) is
  'Mints the reveal link (/r/<secret>) for a collection''s recipient. '
  'Organizer only. The secret is returned once and never stored; the row is '
  'both the reveal capability and the claim authority (0010).';

-- Resolves a reveal secret for the web''s reveal route, which runs as
-- service_role. Ids only — no name, no message. Missing, revoked, expired and
-- wrong-kind are ONE answer (42501): the route is not an oracle. STABLE and
-- lock-free, so PostgREST may serve it inside a READ ONLY transaction
-- (0008 §1 is the lesson). Belt and braces on the transaction role, as
-- media_commit (0008 §6): the EXECUTE grant is the boundary; this survives a
-- stray future grant.
create function public.resolve_recipient_link(p_secret text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_link public.recipient_link%rowtype;
  v_role text := coalesce(current_setting('role', true), 'none');
  v_auth uuid;
begin
  if v_role not in ('service_role', 'none') then
    raise exception 'resolve_recipient_link() is the server''s: called as %', v_role
      using errcode = '42501';
  end if;

  select * into v_link
    from public.recipient_link l
   where l.token_hash = app.hash_secret(p_secret);

  if v_link.id is null
     or v_link.kind <> 'reveal'
     or v_link.revoked_at is not null
     or (v_link.expires_at is not null and v_link.expires_at <= clock_timestamp()) then
    raise exception 'link unavailable' using errcode = '42501';
  end if;

  select p.auth_user_id into v_auth from public.person p where p.id = v_link.person_id;

  return jsonb_build_object(
    'link_id',        v_link.id,
    'kind',           v_link.kind,
    'collection_id',  v_link.collection_id,
    'person_id',      v_link.person_id,
    'vault_id',       v_link.vault_id,
    -- Whether the recipient has bound an account. The reveal page can use it
    -- to stop deriving a whole-vault web token once the vault is the app's.
    'person_claimed', v_auth is not null);
end;
$$;

comment on function public.resolve_recipient_link(text) is
  'service_role only. Resolves a reveal secret to (collection, person, vault) '
  'ids for the web reveal route; 42501 for anything that is not a live reveal '
  'link. Never returns content.';

-- The organizer invalidates a reveal link or a handover code. Same semantics
-- as revoke_collection_link (0003 §2): idempotent, organizer of the link's
-- collection only. After this the link neither opens the reveal nor claims.
create function public.revoke_recipient_link(p_link_id uuid)
returns void
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_link public.recipient_link%rowtype;
begin
  select * into v_link from public.recipient_link where id = p_link_id;
  if v_link.id is null or not app.organizes_collection(v_link.collection_id) then
    raise exception 'not the organizer of link %', p_link_id using errcode = '42501';
  end if;

  if v_link.revoked_at is null then
    update public.recipient_link
       set revoked_at = clock_timestamp()
     where id = p_link_id;

    insert into public.recovery_event (person_id, kind, actor_auth_user_id, link_id)
    values (v_link.person_id, 'link_revoked', (select auth.uid()), p_link_id);
  end if;
end;
$$;

-- The handover code: the web mints a Crockford code, shows it once, and sends
-- only its hash (schema.sql §4 — the signature and jsonb are unchanged so
-- /o/account/handover works as written). It is a recipient_link of kind
-- 'handover': claim authority for a recipient who cannot find the reveal link,
-- never a way to open the reveal page. Minting revokes the previous live
-- handover code for the vault, so there is ever only one.
--
-- Refuses `already_has_account` when the recipient has bound an account: a
-- code minted then would be an organizer-initiated takeover, and claim_vault
-- would refuse it anyway (AV003). Saying so at mint time is kinder.
create function public.create_vault_claim(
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
  v_id     uuid;
begin
  if v_issuer is null or not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;
  if p_code_hash is null or octet_length(p_code_hash) <> 32 then
    raise exception 'code hash must be 32 bytes' using errcode = '22023';
  end if;

  select * into v_coll from public.collection where id = p_collection_id;

  select p.auth_user_id into v_auth
    from public.person p where p.id = v_coll.recipient_person_id;
  if v_auth is not null then
    return jsonb_build_object('ok', false, 'reason', 'already_has_account');
  end if;

  update public.recipient_link
     set revoked_at = clock_timestamp()
   where vault_id = v_coll.recipient_vault_id
     and kind = 'handover'
     and claimed_at is null and revoked_at is null;

  insert into public.recipient_link
    (collection_id, person_id, vault_id, kind, token_hash, issued_by, expires_at)
  values
    (p_collection_id, v_coll.recipient_person_id, v_coll.recipient_vault_id,
     'handover', p_code_hash, v_issuer, p_expires_at)
  returning id into v_id;

  insert into public.recovery_event (person_id, kind, actor_auth_user_id, link_id)
  values (v_coll.recipient_person_id, 'link_issued', (select auth.uid()), v_id);

  return jsonb_build_object('ok', true, 'link_id', v_id);
end;
$$;

-- ---------------------------------------------------------------------------
-- §6. claim_vault — the one-shot bind
--
-- authenticated only. Hashes the secret in its first statement and never
-- mentions it again. Locks the link row and the person row (again inside
-- adopt_person), so two claims racing on one link serialise and the second
-- sees AV003.
--
--   42501  not signed in; no such / revoked / expired link. One answer.
--   AV003  the person is already bound to another account, OR has ever been
--          adopted and is not bound to the caller now (the bound auth user
--          was deleted — see the header). The link still opens the reveal; it
--          can never move the vault again. Recovery code or RUNBOOK §5.3.
--   AV004  the caller's own account already holds content; nothing moved.
--          Sign in with a fresh mailbox and present the link again.
--   ok     {ok:true, reason:'adopted'|'already_yours', person_id, vault_id,
--          released_person_id}. 'already_yours' is a replayed form.
--
-- Returns ids only. Whether the claimant can then READ anything is decided by
-- RLS on person.auth_user_id, which this call has just set — tests/06 asserts
-- both halves of that.
-- ---------------------------------------------------------------------------
create function public.claim_vault(p_reveal_token text)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_hash   bytea := app.hash_secret(coalesce(p_reveal_token, ''));
  v_auth   uuid  := (select auth.uid());
  v_link   public.recipient_link%rowtype;
  v_bound  uuid;
  v_result jsonb;
  v_reason text;
begin
  if v_auth is null then
    raise exception 'claim_vault(): not signed in' using errcode = '42501';
  end if;

  select * into v_link
    from public.recipient_link l
   where l.token_hash = v_hash
   for update;

  if v_link.id is null
     or v_link.revoked_at is not null
     or (v_link.expires_at is not null and v_link.expires_at <= clock_timestamp()) then
    raise exception 'link unavailable' using errcode = '42501';
  end if;

  -- ONCE means ever, not currently. person.auth_user_id is ON DELETE SET NULL
  -- (0001), so a deleted auth user makes the person row look unclaimed; the
  -- audit trail says otherwise. A person who has ever been adopted — by any
  -- link, or by a recovery code — is claim authority for nobody but the
  -- account bound right now. The person row is locked here so that this
  -- check and the bind in adopt_person see one consistent binding.
  select p.auth_user_id into v_bound
    from public.person p where p.id = v_link.person_id for update;

  if v_bound is distinct from v_auth
     and exists (select 1 from public.recovery_event e
                  where e.person_id = v_link.person_id
                    and e.kind in ('claim_redeemed', 'code_redeemed')) then
    raise exception 'vault already claimed (person %)', v_link.person_id
      using errcode = 'AV003';
  end if;

  -- may_displace is FALSE: see the header. This is the rule.
  v_result := app.adopt_person(v_link.person_id, 'claim_redeemed', false, v_link.id);
  v_reason := v_result ->> 'reason';

  if not (v_result ->> 'ok')::boolean then
    if v_reason = 'claimed_by_other' then
      raise exception 'vault already claimed (person %)', v_link.person_id
        using errcode = 'AV003';
    elsif v_reason = 'account_not_empty' then
      raise exception 'the signed-in account already holds content; nothing was moved'
        using errcode = 'AV004';
    else
      raise exception 'link unavailable' using errcode = '42501';
    end if;
  end if;

  if v_reason = 'adopted' then
    update public.recipient_link
       set claimed_at = clock_timestamp()
     where id = v_link.id;
  end if;

  return v_result;
end;
$$;

comment on function public.claim_vault(text) is
  'One-shot bind of auth.uid() to the recipient named by a reveal link or '
  'handover code (0010). SQLSTATE AV003 already claimed — ever, per '
  'recovery_event, so a deleted auth user does not reopen the claim — AV004 '
  'caller''s account not empty, 42501 not signed in / no such / revoked / '
  'expired. Returns ids only; RLS decides what the claimant may read afterwards.';

-- ---------------------------------------------------------------------------
-- §7. The organizer's view: "claimed by <email>"
--
-- The visible mitigation for a link that leaked before the first claim. The
-- organizer of the collection — and nobody else — learns whether the
-- recipient's person row is bound, when, via which kind of link, and the
-- mailbox it is bound to. The address is read from auth.users at call time,
-- never copied into a row (schema.sql: "the email is in GoTrue and has no
-- business being duplicated here"). Nothing else is exposed: no ids the
-- organizer does not already hold, no content.
-- ---------------------------------------------------------------------------
create function public.collection_claim_status(p_collection_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_coll  public.collection%rowtype;
  v_auth  uuid;
  v_user  jsonb;
  v_event public.recovery_event%rowtype;
  v_kind  text;
begin
  if not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;

  select * into v_coll from public.collection where id = p_collection_id;

  select p.auth_user_id into v_auth
    from public.person p where p.id = v_coll.recipient_person_id;

  if v_auth is null then
    return jsonb_build_object('ok', true, 'collection_id', p_collection_id,
                              'claimed', false, 'claimed_at', null,
                              'claimed_via', null, 'claimed_by_email', null);
  end if;

  select to_jsonb(u) into v_user from auth.users u where u.id = v_auth;

  select * into v_event
    from public.recovery_event e
   where e.person_id = v_coll.recipient_person_id
     and e.kind in ('claim_redeemed', 'code_redeemed')
   order by e.occurred_at desc
   limit 1;

  select l.kind into v_kind from public.recipient_link l where l.id = v_event.link_id;

  return jsonb_build_object(
    'ok', true,
    'collection_id', p_collection_id,
    'claimed', true,
    'claimed_at', v_event.occurred_at,
    'claimed_via', case when v_event.kind = 'code_redeemed' then 'recovery_code' else v_kind end,
    'claimed_by_email', v_user ->> 'email');
end;
$$;

comment on function public.collection_claim_status(uuid) is
  'Organizer only. Whether the recipient has bound an account, when, via '
  'which kind of link, and the mailbox — so a wrong claim is seen (0010).';

-- ---------------------------------------------------------------------------
-- §8. Privileges
--
-- Nothing to anon: 0003's three functions remain the complete unauthenticated
-- surface (tests/03 TEST 12). app.adopt_person is service_role only — it is
-- reached through the two wrappers, each of which has proved possession.
-- resolve_recipient_link is service_role only — it is the reveal route's.
-- ---------------------------------------------------------------------------
do $$
declare fn text;
begin
  foreach fn in array array[
    'app.adopt_person(uuid, text, boolean, uuid)',
    'public.issue_recovery_code(bytea)',
    'public.revoke_recovery_code()',
    'public.redeem_recovery_code(bytea)',
    'public.recovery_factors()',
    'public.create_recipient_link(uuid, timestamptz)',
    'public.resolve_recipient_link(text)',
    'public.revoke_recipient_link(uuid)',
    'public.create_vault_claim(uuid, bytea, timestamptz)',
    'public.claim_vault(text)',
    'public.collection_claim_status(uuid)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated', fn);
    execute format('grant execute on function %s to service_role', fn);
  end loop;

  foreach fn in array array[
    'public.issue_recovery_code(bytea)',
    'public.revoke_recovery_code()',
    'public.redeem_recovery_code(bytea)',
    'public.recovery_factors()',
    'public.create_recipient_link(uuid, timestamptz)',
    'public.revoke_recipient_link(uuid)',
    'public.create_vault_claim(uuid, bytea, timestamptz)',
    'public.claim_vault(text)',
    'public.collection_claim_status(uuid)'
  ] loop
    execute format('grant execute on function %s to authenticated', fn);
  end loop;
end $$;
