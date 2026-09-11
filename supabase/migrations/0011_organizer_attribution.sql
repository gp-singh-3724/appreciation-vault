-- ============================================================================
-- 0011_organizer_attribution.sql — the organizer can see who wrote each message
-- they are being asked to judge, and the operator can see where vaults came
-- from.
--
--   §1  app.person_visible() gains a fourth branch: a CONTRIBUTOR to a
--       collection the caller organizes, for as long as that contribution is
--       still the organizer's to decide on.
--   §2  public.adoption_counts() — the Stage 1→2 gate, counted in SQL, for the
--       operator alone. Nothing user-facing reads it, ever.
--
-- WHY THIS IS A MISSING BRANCH RATHER THAN A POLICY CHANGE.
--
-- FEATURES.md §4.6 makes the organizer read every message before it reaches the
-- recipient, and calls it a v1 non-negotiable: "a 'write anything to this
-- person' link is an abuse vector." The one fact a human actually uses to judge
-- whether a message is acceptable is who wrote it — a sentence from an aunt and
-- the same sentence from a stranger are different objects. Today the organizer
-- has that fact withheld: app.person_visible() (0002) allows the caller, a
-- person who contributes to a vault the CALLER OWNS, and a party to a collection
-- the caller organizes (recipient and organizer). A contributor to a collection
-- the caller organizes is none of the three, because the vault belongs to the
-- RECIPIENT, not to the organizer. So `author:person(display_name)` resolved to
-- null on every moderation card and the entire v1 safety check was performed
-- blind. No decision is being overturned here; the branch was simply never
-- written.
--
-- WHAT THIS WIDENS, EXACTLY.
--
-- The organizer of a collection may SELECT the person row of someone who has
-- written into that collection, while that contribution is unrevealed. The
-- SELECT grant on public.person (0002) is
-- (id, display_name, timezone, locale, created_at, updated_at), so three
-- columns beyond the name come with it:
--
--   * timezone — the contributor's IANA zone, which NO surface reads and none
--     should. It is there because it is in the column grant, not because
--     anything wants it. Worth knowing it is disclosed: 'Asia/Kolkata' against a
--     name is a coarse location signal about a third party who never
--     authenticated.
--   * locale   — the body_lang the contributor was writing in, which the
--     organizer already sees in the message itself.
--   * created_at / updated_at — when submit_contribution minted the row, which
--     the organizer already sees as the item's own created_at.
--
-- auth_user_id is in no SELECT grant and stays unreadable, so this discloses
-- nothing about whether a contributor has an account.
--
-- WHAT IT IS STILL NOT. person is NOT A DIRECTORY, and this branch does not make
-- it one. It is reachable only from a person id the caller could already hold,
-- and only through a join that requires an item of the caller's own collection.
-- An organizer cannot enumerate person rows, cannot look up a name they were not
-- written to by, and learns nothing about people who contributed to anybody
-- else's collection. public.submit_contribution has taken no caller-supplied
-- author id since 0008 §2, so a person id readable here is not usable to
-- attribute a forged message to that person.
--
-- WHY `revealed_at is null`. 0008 §3 ended organizer authority at the ITEM's
-- reveal: item_select_organizer is `collection_id is not null and revealed_at is
-- null and app.organizes_collection(collection_id)`. This branch carries the
-- identical condition so that a name is visible exactly on the cards the
-- organizer can still read and still decide — no wider. Once a message is in the
-- recipient's hands, who wrote it is the recipient's business (they hold it
-- through their own relationship rows) and an ex-organizer is told nothing. A
-- message still pending after the birthday keeps both its body and its name,
-- which is what keeps TECH.md §7.1 rule 4 and 0008 §3 intact: it is still
-- approvable, and t_item_reveal_late_approval still delivers it.
--
-- Conventions of 0003 and 0008: SECURITY DEFINER, search_path = '', every
-- reference schema-qualified. No function here reads, moves or logs message
-- content (TECH.md §6).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1. The fourth branch.
--
-- The first three are reproduced verbatim from 0002 — this is a replace, not a
-- patch, so dropping one of them silently would be a privilege change nobody
-- asked for. SECURITY DEFINER, so the inner read of public.item is not itself
-- subject to item_select_organizer and cannot recurse through the policy that
-- calls this function.
-- ---------------------------------------------------------------------------

create or replace function app.person_visible(p_person_id uuid)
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
     -- 0011 §1: someone who wrote into a collection this caller organizes, for
     -- as long as that message is still the organizer's to decide on.
     or exists (
          select 1
            from public.item i
            join public.collection c on c.id = i.collection_id
            join public.person o     on o.id = c.organizer_person_id
           where i.author_person_id = p_person_id
             and i.collection_id is not null
             and i.revealed_at is null
             and o.auth_user_id = (select auth.uid())
        )
$$;

comment on function app.person_visible(uuid) is
  'A person is visible to the caller if it is the caller, if they contribute to '
  'a vault the caller owns, if they are a party to a collection the caller '
  'organizes, or — 0011 §1 — if they wrote an unrevealed message into a '
  'collection the caller organizes, so that moderation is not performed blind '
  '(FEATURES.md 4.6). Nothing else: public.person is not a directory, and no '
  'branch of this function can be reached without a person id the caller could '
  'already hold.';

-- ---------------------------------------------------------------------------
-- §2. public.adoption_counts() — the Stage 1→2 gate, counted where the facts
--     already are.
--
-- STRATEGY.md's Stage 1→2 gate is "contributors open their own empty vault at a
-- measurable rate", and the web offer that produces them ("Start a vault of your
-- own", SentPanel.svelte → `/`) now has a real destination. Measurable has to
-- mean something, so here is the measurement — and it is deliberately the
-- smallest possible one: a read-only aggregate over rows that already exist, no
-- new write endpoint, no event table, no analytics service, nothing asked of
-- anybody and nothing new stored about anybody.
--
-- HOW A VAULT'S ORIGIN IS KNOWN, WITH NO NEW COLUMN. create_collection (0005)
-- mints the recipient's person row with NO auth_user_id and a vault to go with
-- it; the Android app's provisionVault inserts a person row carrying the
-- account's auth_user_id and then a vault for it. So the origin of a vault is
-- already written down in who owns it:
--
--   gift_unclaimed  the owner is the recipient of a collection and has never
--                   been bound to an account — the vault somebody else made.
--   gift_claimed    the same, after the recipient claimed it (0010 §6).
--   organizer       the owner organizes a collection: they came through the
--                   organizer door, not the growth loop. Counting these as
--                   adoption would let the product's own funnel flatter itself.
--   own             an account with a vault, party to no collection at all.
--                   THIS IS THE GATE'S NUMERATOR: somebody who signed in and
--                   started a vault for themselves.
--   detached        no account, no collection — the emptied person row
--                   app.adopt_person released (RUNBOOK.md §6.4 sweeps by it).
--                   Broken out so that residue can never hide inside `own`.
--
-- `claimed` FOLLOWS THE CLAIM'S OWN RULE, NOT THE BINDING. person.auth_user_id
-- is `on delete set null` (0001), so an erased auth user leaves a claimed person
-- row looking untouched — which is exactly why claim_vault refuses on "has this
-- person EVER been adopted" (0010 §6, AV003) rather than on the binding. This
-- counts the same way, off recovery_event, so the number agrees with the rule.
--
-- WHAT THE DENOMINATOR IS, AND WHAT IT IS NOT. `contributions` counts items
-- written into a collection. It is NOT a count of people: submit_contribution
-- mints a fresh person row per submission on purpose (0008 §2 — the alternative
-- is an impersonation primitive), so one aunt writing twice is two of these and
-- nothing in the schema can join her two rows, or join either of them to an
-- account she opens later. That is a deliberate privacy property and this
-- function does not erode it: there is no per-person funnel here and cannot be
-- one. The rate it yields is therefore a LOWER bound on the rate per human, and
-- `own_still_empty` says how many of the vaults opened are still empty — a vault
-- opened and never used is not adoption and should not be read as it.
--
-- WHERE THIS MAY BE READ: an operator's psql session. Nowhere else. It is
-- service_role-only for the same reason scheduler_health is, and DESIGN.md §13
-- adds a second, harder reason — no counter, badge or number reaches a person
-- using this product, and a number about how many OTHER people kept something is
-- the worst of them. Nothing in web/, worker/ or androidApp/ calls this.
--
-- No name, no address, no message content, nothing identifying anybody: counts
-- and one timestamp (TECH.md §6).
-- ---------------------------------------------------------------------------

create or replace function public.adoption_counts(
  p_since timestamptz default '-infinity'::timestamptz
)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  with origin as (
    select
      exists (select 1 from public.item i where i.vault_id = v.id) as has_items,
      case
        when exists (select 1
                       from public.collection c
                      where c.recipient_person_id = p.id)
          then case
                 when p.auth_user_id is not null
                   or exists (select 1
                                from public.recovery_event e
                               where e.person_id = p.id
                                 and e.kind in ('claim_redeemed', 'code_redeemed'))
                   then 'gift_claimed'
                 else 'gift_unclaimed'
               end
        when p.auth_user_id is null then 'detached'
        when exists (select 1
                       from public.collection c
                      where c.organizer_person_id = p.id)
          then 'organizer'
        else 'own'
      end as kind
      from public.vault v
      join public.person p on p.id = v.owner_person_id
     where v.created_at >= p_since
  )
  select jsonb_build_object(
    'since',            p_since,
    'vaults',           (select count(*) from origin),
    'own',              (select count(*) from origin where kind = 'own'),
    'own_still_empty',  (select count(*) from origin where kind = 'own' and not has_items),
    'organizer',        (select count(*) from origin where kind = 'organizer'),
    'gift_claimed',     (select count(*) from origin where kind = 'gift_claimed'),
    'gift_unclaimed',   (select count(*) from origin where kind = 'gift_unclaimed'),
    'detached',         (select count(*) from origin where kind = 'detached'),
    'contributions',    (select count(*) from public.item i
                          where i.collection_id is not null
                            and i.created_at >= p_since)
  );
$$;

comment on function public.adoption_counts(timestamptz) is
  'The Stage 1-2 gate, counted off rows that already exist: where vaults came '
  'from (own / organizer / gift_claimed / gift_unclaimed / detached) against '
  'the contributions that saw the offer. `own` is the numerator — an account '
  'with a vault and no collection. `contributions` counts SUBMISSIONS, not '
  'people (0008 §2 mints a person row per submission and nothing joins them), '
  'so the rate is a lower bound. Operator-only: service_role, never rendered to '
  'anybody (DESIGN.md §13).';

-- Operator-only, exactly as public.scheduler_health() (0007). A count of how
-- many people kept something must not be reachable from a browser.
revoke execute on function public.adoption_counts(timestamptz)
  from public, anon, authenticated;
grant  execute on function public.adoption_counts(timestamptz) to service_role;
