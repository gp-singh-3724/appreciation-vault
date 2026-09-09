\set ON_ERROR_STOP on
\pset tuples_only on
\pset format unaligned

-- ── TEST 1 ── app.stamp() must be strictly monotonic per vault.
-- This is the FLAG 3 fix: now() is transaction-start time, so a cursor over
-- (updated_at, id) built on now() permanently skips rows committed out of order.
do $$
declare v uuid; a timestamptz; b timestamptz; c timestamptz;
begin
  select id into v from public.vault limit 1;
  if v is null then raise exception 'no vault in seed data'; end if;
  a := app.stamp(v); b := app.stamp(v); c := app.stamp(v);
  if not (a < b and b < c) then
    raise exception 'STAMP NOT MONOTONIC: % % %', a, b, c;
  end if;
  raise notice 'TEST 1 stamp strictly monotonic within one txn: PASS';
end $$;

-- ── TEST 2 ── stamp must beat now(): three stamps inside ONE transaction must
-- differ, where three now() calls would be identical.
do $$
declare v uuid; n1 timestamptz; n2 timestamptz; s1 timestamptz; s2 timestamptz;
begin
  select id into v from public.vault limit 1;
  n1 := now(); n2 := now();
  s1 := app.stamp(v); s2 := app.stamp(v);
  if n1 <> n2 then raise exception 'now() unexpectedly advanced'; end if;
  if s1 = s2 then raise exception 'STAMP COLLIDES LIKE now() — the cursor bug is NOT fixed'; end if;
  raise notice 'TEST 2 stamp advances where now() does not: PASS';
end $$;


-- Tests 3-8 live in 02_reveal_rls_sync.sql
