-- ============================================================================
-- 0009_remove_payments.sql — the product is free. Payments are removed, not
-- disabled: the RPC, the columns and the check constraint all go.
--
-- The earlier model ("organizer pays once per collection", STRATEGY.md §3/§5)
-- is overruled by the owner's decision. Contributing was always free and the
-- vault was always free; the only thing money ever gated was SCHEDULING the
-- reveal (0004 §2). That gate is the one thing this migration changes.
--
-- What must NOT change, and does not (TECH.md §7.1):
--   - schedule_reveal still verifies the organizer (42501), refuses a cancelled
--     collection (22023), refuses a reveal_at that is not in the future
--     (22023), and books the job at the intent-derived instant with not_after
--     at the end of the recipient's local day. Only the `paid` check is gone.
--   - app.execute_reveal never read the payment columns (0004 §3 said so in
--     its own body). §4 re-issues it with that comment gone and nothing else
--     changed. Moderation before reveal, rule 4 (incomplete moderation never
--     blocks), idempotency, the sync model and the RLS/grant perimeter are
--     all exactly as 0008 left them.
--   - sync_pull's collection projection is `*` (0003 §6); with the columns
--     gone the payload simply no longer carries them. No replacement needed.
--
-- Column readers, found by grepping every migration for paid / paid_at /
-- currency / amount_minor / payment_provider / payment_ref:
--   0001  the collection columns and collection_paid_shape   → dropped here
--   0004  public.mark_collection_paid                        → dropped here
--   0004  public.schedule_reveal (the gate)                   → replaced here
--   0005  the mark_collection_paid ACL revoke                 → moot, function gone
--   0004  a comment inside app.execute_reveal's body           → re-issued in §4
-- set_collection_state (0003 §5) never read them; it only routes 'scheduled'
-- and 'revealed' to schedule_reveal and the clock, which is still right.
--
-- Conventions are those of 0003: SECURITY DEFINER functions set
-- search_path = '' and schema-qualify every reference.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- §1. schedule_reveal without the payment gate.
--
-- CREATE OR REPLACE keeps the function's ACL: 0005 §3 revoked it from public
-- and anon and granted it to authenticated, and that stays. Re-affirmed
-- below anyway so this file is safe to read on its own.
-- ---------------------------------------------------------------------------

create or replace function public.schedule_reveal(p_collection_id uuid)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_coll      public.collection%rowtype;
  v_not_after timestamptz;
  v_job       bigint;
begin
  if not app.organizes_collection(p_collection_id) then
    raise exception 'not the organizer of collection %', p_collection_id
      using errcode = '42501';
  end if;

  select * into v_coll from public.collection where id = p_collection_id for update;

  if v_coll.state = 'revealed' then
    return jsonb_build_object('collection_id', p_collection_id, 'already_revealed', true);
  end if;
  if v_coll.state = 'cancelled' then
    raise exception 'collection % is cancelled', p_collection_id using errcode = '22023';
  end if;

  -- reveal_at is derived from the intent by t_collection_reveal_at and
  -- recomputed nightly by app.recompute_reveal_instants().
  if v_coll.reveal_at <= clock_timestamp() then
    raise exception 'reveal_at % is not in the future', v_coll.reveal_at
      using errcode = '22023';
  end if;

  -- TECH.md §7.1 rule 3: end of the RECIPIENT's local day.
  v_not_after := ((v_coll.reveal_local_date + 1)::timestamp
                    at time zone v_coll.reveal_timezone) - interval '1 microsecond';

  update public.collection set state = 'scheduled'
   where id = p_collection_id and state is distinct from 'scheduled';

  v_job := app.enqueue_job(
    'reveal',
    'collection:' || p_collection_id::text,
    v_coll.reveal_at,
    v_not_after,
    jsonb_build_object('collection_id', p_collection_id));

  return jsonb_build_object('collection_id', p_collection_id,
                            'job_id', v_job,
                            'run_at', v_coll.reveal_at,
                            'not_after', v_not_after);
end;
$$;

comment on function public.schedule_reveal(uuid) is
  'Books the reveal job for a collection at its intent-derived instant. '
  'Organizer only (42501); refuses a cancelled collection or a reveal_at that '
  'is not in the future (22023). Free since 0009: there is no payment gate.';

revoke execute on function public.schedule_reveal(uuid) from public, anon;
grant  execute on function public.schedule_reveal(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- §2. The payment RPC is gone.
--
-- Not revoked, not stubbed: dropped. A webhook handler that still called it
-- gets 42883 from PostgREST, which is the correct answer for a product with
-- no payment provider. The generated TypeScript types lose the entry too, so
-- a caller left behind in web/ or worker/ fails to compile.
-- ---------------------------------------------------------------------------

drop function public.mark_collection_paid(uuid, text, text, text, bigint);

-- ---------------------------------------------------------------------------
-- §3. The payment columns are gone.
--
-- The constraint would be dropped implicitly with its columns; it is dropped
-- explicitly so the intent is in the file and not in Postgres's cascade rules.
-- Nothing in schema app or public references these columns after §1–§2:
-- no policy (0002), no trigger, no view, no other function.
-- ---------------------------------------------------------------------------

alter table public.collection drop constraint collection_paid_shape;

alter table public.collection
  drop column paid,
  drop column paid_at,
  drop column currency,
  drop column amount_minor,
  drop column payment_provider,
  drop column payment_ref;

-- ---------------------------------------------------------------------------
-- §4. app.execute_reveal, re-issued without its payment note.
--
-- The function never read a payment column; 0004 §3 said so in a comment
-- inside its own body, and that comment is the last mention of payment in
-- any live function (pg_get_functiondef over schemas app and public). It is
-- replaced here so the live catalog carries no payment identifier at all.
--
-- The body below is 0004 §3's body VERBATIM except for that one comment.
-- CREATE OR REPLACE keeps the owner and the ACL (0002 revoked every app
-- function from public, anon and authenticated; 0004 granted them to
-- service_role only, and that is what the worker calls through). The four scheduler
-- rules of TECH.md §7.1 are exactly as before: the state = 'scheduled' guard
-- is the only precondition, incomplete moderation never blocks, replay is a
-- no-op, and t_item_reveal_late_approval (0004) still delivers late
-- approvals. supabase/tests/03_free_scheduling.sql TEST 10c drives it
-- through app.run_job; 0001, 02 and 05 call it directly.
-- ---------------------------------------------------------------------------

create or replace function app.execute_reveal(p_collection_id uuid)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  v_coll        public.collection%rowtype;
  v_now         timestamptz := clock_timestamp();
  v_revealed    integer := 0;
  v_outstanding integer := 0;
  v_n           integer;
begin
  select * into v_coll from public.collection where id = p_collection_id for update;

  if v_coll.id is null then
    raise exception 'no such collection %', p_collection_id using errcode = '23503';
  end if;

  -- Replay: a no-op that reports success.
  if v_coll.state = 'revealed' then
    return jsonb_build_object('collection_id', p_collection_id,
                              'already_revealed', true,
                              'revealed', 0, 'outstanding', 0);
  end if;

  -- A cancelled collection reveals nothing, and that is also a success: the
  -- job must not sit in the queue failing forever.
  if v_coll.state = 'cancelled' then
    return jsonb_build_object('collection_id', p_collection_id,
                              'cancelled', true, 'revealed', 0, 'outstanding', 0);
  end if;

  -- The guard. Only a scheduled collection reveals.
  update public.collection set state = 'revealed'
   where id = p_collection_id and state = 'scheduled';
  get diagnostics v_n = row_count;
  if v_n = 0 then
    raise exception 'collection % is % , not scheduled', p_collection_id, v_coll.state
      using errcode = '22023';
  end if;

  -- NOTE: nothing else is consulted anywhere in this function. Scheduling is
  -- the only gate (public.schedule_reveal, 0009 §1). Once scheduled, the
  -- reveal fires unconditionally (TECH.md §7.1 rule 1, RUNBOOK.md §0).

  update public.item
     set revealed_at = v_now
   where collection_id = p_collection_id
     and moderation_state = 'approved'
     and revealed_at is null;
  get diagnostics v_revealed = row_count;

  select count(*) into v_outstanding
    from public.item i
   where i.collection_id = p_collection_id
     and i.moderation_state in ('pending', 'auto_held');

  if v_outstanding > 0 then
    -- The birthday happens anyway (TECH.md §7.1 rule 4). The organizer is told
    -- what is still waiting and can approve at any point afterwards; each of
    -- those approvals reveals its own item immediately, through
    -- t_item_reveal_late_approval below. No second reveal job is enqueued and
    -- none is needed — the remainder is not on a timer, it is on the organizer.
    update public.collection
       set moderation_outstanding_at = v_now
     where id = p_collection_id;

    perform app.enqueue_job(
      'notify.moderation_outstanding',
      'collection:' || p_collection_id::text || ':' || to_char(v_now, 'YYYYMMDDHH24MISS'),
      v_now, null,
      jsonb_build_object('collection_id', p_collection_id, 'outstanding', v_outstanding));
  end if;

  perform app.enqueue_job(
    'notify.reveal',
    'collection:' || p_collection_id::text,
    v_now, null,
    jsonb_build_object('collection_id', p_collection_id,
                       'recipient_person_id', v_coll.recipient_person_id,
                       'revealed', v_revealed));

  return jsonb_build_object('collection_id', p_collection_id,
                            'already_revealed', false,
                            'revealed', v_revealed,
                            'outstanding', v_outstanding);
end;
$$;
