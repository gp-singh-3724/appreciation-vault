\set ON_ERROR_STOP on
\pset tuples_only on

-- TEST 10: anon must NOT be able to mark a collection paid. Payment gates
-- scheduling (STRATEGY.md §3), so an executable-by-PUBLIC mark_collection_paid
-- means anyone with the publishable key can book a reveal for free.
do $$
declare p oid; anon_can bool; auth_can bool; svc_can bool;
begin
  select oid into p from pg_proc where proname='mark_collection_paid'
    and pronamespace='public'::regnamespace;
  if p is null then raise exception 'mark_collection_paid missing'; end if;
  anon_can := has_function_privilege('anon', p, 'EXECUTE');
  auth_can := has_function_privilege('authenticated', p, 'EXECUTE');
  svc_can  := has_function_privilege('service_role', p, 'EXECUTE');
  if anon_can then raise exception 'PAYMENT GATE BYPASSABLE: anon can mark_collection_paid'; end if;
  if auth_can then raise exception 'PAYMENT GATE BYPASSABLE: authenticated can mark_collection_paid'; end if;
  if not svc_can then raise exception 'service_role cannot mark_collection_paid — webhooks broken'; end if;
  raise notice 'TEST 10 mark_collection_paid is service_role only: PASS';
end $$;

-- TEST 11: create_collection exists and is callable by an authenticated
-- organiser but not by anon.
do $$
declare p oid;
begin
  select oid into p from pg_proc where proname='create_collection'
    and pronamespace='public'::regnamespace;
  if p is null then raise exception 'create_collection MISSING — /o/new cannot work'; end if;
  if has_function_privilege('anon', p, 'EXECUTE') then
    raise exception 'anon can create collections'; end if;
  if not has_function_privilege('authenticated', p, 'EXECUTE') then
    raise exception 'authenticated cannot create collections'; end if;
  raise notice 'TEST 11 create_collection exists, authenticated only: PASS';
end $$;

-- TEST 12: no OTHER security-definer public function is left executable by
-- PUBLIC. This is the class of bug, not just the one instance.
do $$
declare leaky text;
begin
  select string_agg(p.oid::regprocedure::text, ', ') into leaky
    from pg_proc p
   where p.pronamespace='public'::regnamespace
     and p.prosecdef
     and has_function_privilege('anon', p.oid, 'EXECUTE')
     -- The allowlist is exactly the contributor surface: a contributor never
     -- authenticates (STRATEGY.md §4), so these four MUST be anon-executable.
     -- Anything else appearing here is a new instance of the class of bug that
     -- made mark_collection_paid bypassable, and should fail this test.
     -- own upload with the receipt secret submit_contribution issued, and a
     -- contributor never authenticates. The function verifies the receipt (or
     -- vault ownership) itself and answers 42501 to everything else; tests/04
     -- exercises both refusals.
     and p.proname not in ('submit_contribution','collection_preview',
                           'revoke_by_receipt','create_collection_link');
  if leaky is not null then
    raise exception 'SECURITY DEFINER functions executable by anon: %', leaky;
  end if;
  raise notice 'TEST 12 no unintended definer function is anon-executable: PASS';
end $$;
