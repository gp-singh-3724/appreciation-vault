-- ============================================================================
-- 0005 — close the payment ACL hole, and land create_collection.
--
-- Two gaps found by executing M2 rather than reading it. Neither was fixable
-- from inside the web area, because both live in SQL.
-- ============================================================================

-- ── 1. mark_collection_paid was executable by PUBLIC ────────────────────────
--
-- Postgres grants EXECUTE on a new function to PUBLIC by default, so the ACL
-- read `=X/postgres postgres=X/postgres service_role=X/postgres` — that
-- leading `=X` is PUBLIC. has_function_privilege('anon', ...) returned true.
--
-- Anyone holding the publishable anon key could therefore mark ANY collection
-- paid. And because STRATEGY.md §3 makes payment gate SCHEDULING — deliberately,
-- so an expired card can never kill a birthday — marking paid is what unlocks
-- booking a reveal. The whole payment gate was bypassable with one RPC call.
--
-- Payment state is only ever written by a verified provider webhook arriving as
-- service_role. No browser session may write it, which is why this is a revoke
-- and not a policy.
revoke execute on function public.mark_collection_paid(uuid, text, text, text, bigint)
  from public, anon, authenticated;

-- ── 2. create_collection did not exist ─────────────────────────────────────
--
-- /o/new called it and got a 404 from PostgREST, so no collection could be
-- created through the product at all. It must be SECURITY DEFINER: it writes
-- four rows in one transaction, and the recipient's person row is unreachable
-- under 0002's person_insert_self policy precisely because a recipient has no
-- account and never authenticates.
create or replace function public.create_collection(
  p_recipient_name      text,
  p_recipient_timezone  text,
  p_recipient_locale    text,
  p_occasion            text,
  p_reveal_local_date   date,
  p_reveal_local_time   time,
  p_deadline_local_date date,
  p_surprise            boolean)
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

  -- The recipient exists with no account and never authenticates here.
  insert into public.person (display_name, timezone, locale)
  values (p_recipient_name, p_recipient_timezone, p_recipient_locale)
  returning id into v_recipient;

  insert into public.vault (owner_person_id) values (v_recipient)
  returning id into v_vault;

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

revoke execute on function public.create_collection(
  text, text, text, text, date, time, date, boolean) from public, anon;
grant execute on function public.create_collection(
  text, text, text, text, date, time, date, boolean) to authenticated;

-- ── 3. schedule_reveal: defence in depth, not a hole ───────────────────────
--
-- schedule_reveal is SECURITY DEFINER and was also executable by PUBLIC, but
-- unlike mark_collection_paid it verifies its caller: an anon call raises
-- 42501 "not the organizer", and it separately refuses an unpaid collection.
-- Verified empirically, not assumed.
--
-- The grant is nonetheless useless — only an authenticated organiser can ever
-- succeed — so it is removed. The internal check stays the primary defence;
-- this is the second one. mark_collection_paid deliberately has no such check,
-- because a provider webhook has no session to check, which is exactly why its
-- ACL was the real vulnerability and this one is only hygiene.
revoke execute on function public.schedule_reveal(uuid) from public, anon;
grant  execute on function public.schedule_reveal(uuid) to authenticated;
