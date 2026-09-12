-- ============================================================================
-- seed.sql — LOCAL DEVELOPMENT FIXTURES ONLY.
--
-- Runs after the migrations on `supabase db reset`. Never run against a real
-- project: it writes fixed uuids and a well-known link secret.
--
-- VERIFICATION NOTE. Docker is not running here, so this was never executed by
-- the Supabase CLI. It WAS executed against a throwaway PostgreSQL 17.11
-- cluster carrying the four migrations, with a stand-in auth.users table. The
-- auth.users insert is wrapped in an exception handler precisely because the
-- real GoTrue table has columns this file does not know about — if it fails,
-- the fixtures still load with no linked accounts (a Person may exist with no
-- account, FEATURES.md §3) and you sign up through the app instead.
--
-- The fixture messages below are invented, not from the Stage 0 corpus. Real
-- worked examples (PROMPTS.md §4.1) are anonymised with permission and belong
-- in the app's translated resources, not in a database seed.
-- ============================================================================

-- The dev link secret. `supabase db reset` prints nothing, so it is written
-- here in the open on purpose:
--
--     http://127.0.0.1:5173/c/devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00
--
-- Only its sha256 reaches the database, exactly as in production.

do $$
declare
  v_recipient uuid := 'aaaaaaaa-0000-0000-0000-00000000a001';
  v_organizer uuid := 'aaaaaaaa-0000-0000-0000-00000000a002';
  v_friend    uuid := 'aaaaaaaa-0000-0000-0000-00000000a003';
  v_vault     uuid := 'bbbbbbbb-0000-0000-0000-00000000b001';
  v_coll      uuid := 'cccccccc-0000-0000-0000-00000000c001';
  v_rule      uuid := 'dddddddd-0000-0000-0000-00000000d001';
  v_secret    text := 'devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00';
  v_auth_r    uuid := null;
  v_auth_o    uuid := null;
  v_type      public.item_type;
begin
  -- GoTrue looks a user up by (email, aud), not by email alone, and it creates
  -- one when that lookup misses. A row carrying only (id, email) is therefore
  -- WORSE than no row at all: the lookup misses, GoTrue tries to insert, and
  -- `users_email_partial_key` rejects it with a 500. Signing in as the
  -- organizer then fails forever, on every local checkout, with an error that
  -- names a unique index and not the cause. So these rows are written the way
  -- GoTrue writes them — aud, role, a confirmed email, provider metadata, and
  -- the matching auth.identities row — or not at all.
  begin
    -- confirmation_token, recovery_token, email_change_token_new and
    -- email_change are the four text columns on auth.users with no '' default.
    -- GoTrue scans them into plain Go strings, so a NULL is not "no token" —
    -- it is `converting NULL to string is unsupported` on every lookup, which
    -- surfaces as another 500 at sign-in. The remaining token columns already
    -- default to ''.
    insert into auth.users (
      instance_id, id, aud, role, email, encrypted_password, email_confirmed_at,
      raw_app_meta_data, raw_user_meta_data, created_at, updated_at,
      confirmation_token, recovery_token, email_change_token_new, email_change)
    values
      ('00000000-0000-0000-0000-000000000000',
       '11111111-1111-1111-1111-111111111111', 'authenticated', 'authenticated',
       'recipient@example.test', '', clock_timestamp(),
       '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb,
       clock_timestamp(), clock_timestamp(), '', '', '', ''),
      ('00000000-0000-0000-0000-000000000000',
       '22222222-2222-2222-2222-222222222222', 'authenticated', 'authenticated',
       'organizer@example.test', '', clock_timestamp(),
       '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb,
       clock_timestamp(), clock_timestamp(), '', '', '', '')
    on conflict (id) do nothing;

    insert into auth.identities (
      provider_id, user_id, identity_data, provider, created_at, updated_at)
    values
      ('11111111-1111-1111-1111-111111111111',
       '11111111-1111-1111-1111-111111111111',
       '{"sub":"11111111-1111-1111-1111-111111111111","email":"recipient@example.test","email_verified":true}'::jsonb,
       'email', clock_timestamp(), clock_timestamp()),
      ('22222222-2222-2222-2222-222222222222',
       '22222222-2222-2222-2222-222222222222',
       '{"sub":"22222222-2222-2222-2222-222222222222","email":"organizer@example.test","email_verified":true}'::jsonb,
       'email', clock_timestamp(), clock_timestamp())
    on conflict (provider_id, provider) do nothing;

    v_auth_r := '11111111-1111-1111-1111-111111111111';
    v_auth_o := '22222222-2222-2222-2222-222222222222';
  exception when others then
    -- A GoTrue version whose columns differ. Roll the half-written rows back:
    -- a partial auth.users row is the exact failure described above.
    raise notice 'seed: could not link auth.users (%); seeding accountless people', sqlstate;
    delete from auth.identities
     where user_id in ('11111111-1111-1111-1111-111111111111',
                       '22222222-2222-2222-2222-222222222222');
    delete from auth.users
     where id in ('11111111-1111-1111-1111-111111111111',
                  '22222222-2222-2222-2222-222222222222');
    v_auth_r := null;
    v_auth_o := null;
  end;

  insert into public.person (id, auth_user_id, display_name, timezone, locale) values
    (v_recipient, v_auth_r, 'Ananya',  'Asia/Kolkata',  'en'),
    (v_organizer, v_auth_o, 'Kabir',   'Asia/Kolkata',  'en'),
    (v_friend,    null,     'Meera',   'Europe/London', 'en')
  on conflict (id) do nothing;

  insert into public.vault (id, owner_person_id) values (v_vault, v_recipient)
  on conflict (id) do nothing;

  -- Kabir owns one too. "Every signed-in human owns a vault" is an invariant the
  -- app relies on, not a nicety: the auth callback finds a person by way of
  -- their vault (`auth_user_id` is not in the SELECT grant of 0002, so there is
  -- no other way back), and an account-linked person with no vault sends it down
  -- a recovery path that insert-conflicts on the person row and then cannot tell
  -- which of the visible people is the caller — `person_select` is
  -- `app.person_visible(id)`, which for an organizer includes the recipient. The
  -- result was a redirect loop on every organizer sign-in, with the cause logged
  -- three layers away as a 23505. A seeded organizer with no vault is not a
  -- smaller fixture; it is a state the product says cannot exist.
  insert into public.vault (id, owner_person_id)
  values ('bbbbbbbb-0000-0000-0000-00000000b002', v_organizer)
  on conflict (id) do nothing;

  -- Reveal intent, not an instant: local date, local time, IANA zone.
  insert into public.collection (
    id, organizer_person_id, recipient_person_id, recipient_vault_id,
    occasion, deadline_at, reveal_local_date, reveal_local_time, reveal_timezone,
    state, surprise)
  values (
    v_coll, v_organizer, v_recipient, v_vault,
    'birthday', clock_timestamp() + interval '10 days',
    (current_date + 14), '09:00', 'Asia/Kolkata',
    'collecting', true)
  on conflict (id) do nothing;

  insert into public.collection_link (collection_id, token_hash, max_submissions)
  values (v_coll, app.hash_secret(v_secret), 40)
  on conflict (token_hash) do nothing;

  insert into public.relationship (vault_id, person_id, kind) values
    (v_vault, v_friend, 'contributor')
  on conflict (vault_id, person_id) do nothing;

  -- A contributed item: authored_by_owner = false, awaiting moderation, not
  -- revealed. t_item_defaults enforces the last two.
  insert into public.item (
    vault_id, type, author_person_id, authored_by_owner, provenance,
    body, body_lang, collection_id, prompt_id, event_date, event_date_precision)
  values (
    v_vault, 'appreciation', v_friend, false, 'collected',
    jsonb_build_object(
      'what_happened',   'You drove four hours and sat with me at the hospital.',
      'why_it_mattered', 'You did not try to fix it. That was the right thing.'),
    'en', v_coll, 'anchor.showed_up', date '2025-11-02', 'day')
  on conflict do nothing;

  -- The owner's own material (FEATURES.md §5, front door B): authored_by_owner
  -- = true, a sentinel prompt_id, no collection, approved and revealed on the
  -- spot because there is no organizer and no moment to wait for.
  insert into public.item (
    vault_id, type, author_person_id, authored_by_owner, provenance,
    body, prompt_id)
  values (
    v_vault, 'note', v_recipient, true, 'self',
    jsonb_build_object('what_happened',   'Walked to the river before work.',
                       'why_it_mattered', 'Nothing in particular. It was enough.'),
    'self.note')
  on conflict do nothing;

  -- A saved screenshot of someone else's kind message: added BY the owner but
  -- authored by someone else, which is the case that makes authored_by_owner
  -- underivable (FEATURES.md §3.1).
  insert into public.item (
    vault_id, type, author_person_id, authored_by_owner, provenance,
    body, prompt_id)
  values (
    v_vault, 'saved_message', null, false, 'imported',
    jsonb_build_object('what_happened',   'Screenshot from a chat, 2024.',
                       'why_it_mattered', 'I have kept this in my photos for a year.'),
    'import.screenshot')
  on conflict do nothing;

  -- Surfacing: one widget rule with quiet hours and three kinds of blackout.
  insert into public.surfacing_rule (
    id, vault_id, channel, quiet_hours_start, quiet_hours_end, blackout_dates)
  values (
    v_rule, v_vault, 'widget', time '22:00', time '07:30',
    '[{"kind":"annual",        "month":11, "day":2},
      {"kind":"once",          "date":"2027-01-02"},
      {"kind":"annual_window", "start_month":12, "start_day":20,
                               "end_month":1,   "end_day":5}]'::jsonb)
  on conflict (vault_id, channel) do nothing;

  -- Weights key on (authored_by_owner, type), never on type alone. A friend's
  -- note and the owner's note to self are the same TYPE and must not weigh the
  -- same: others' appreciation outranks the owner's own material in anything
  -- shown unprompted (FEATURES.md §1.1, §3.1).
  foreach v_type in array array['appreciation','note','photo','saved_message',
                                'audio','video','milestone']::public.item_type[]
  loop
    insert into public.surfacing_weight (vault_id, rule_id, authored_by_owner, type, weight)
    values (v_vault, v_rule, false, v_type,
            case v_type when 'appreciation' then 1.000 else 0.700 end),
           (v_vault, v_rule, true,  v_type,
            case v_type when 'milestone' then 0.300 else 0.150 end)
    on conflict (rule_id, authored_by_owner, type) do nothing;
  end loop;
end;
$$;
