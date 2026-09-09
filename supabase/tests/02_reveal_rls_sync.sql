\set ON_ERROR_STOP on
\pset tuples_only on

-- TEST 3: reveal idempotency. TECH.md 7.1 — a replay must be a no-op reporting success.
do $$
declare col uuid; st1 text; st2 text; ts1 timestamptz; ts2 timestamptz; n int;
begin
  select id into col from public.collection where reveal_local_date is not null limit 1;
  if col is null then raise notice 'TEST 3 SKIPPED (no collection)'; return; end if;

  -- move it into the state the guard requires, and approve its items
  update public.collection set state = 'scheduled' where id = col;
  update public.item set moderation_state = 'approved'
   where collection_id = col and moderation_state = 'pending';

  perform app.execute_reveal(col);
  select state::text into st1 from public.collection where id = col;
  select max(revealed_at), count(*) into ts1, n from public.item
    where collection_id = col and revealed_at is not null;

  perform app.execute_reveal(col);           -- the replay
  select state::text into st2 from public.collection where id = col;
  select max(revealed_at) into ts2 from public.item
    where collection_id = col and revealed_at is not null;

  if st1 <> st2 then raise exception 'REVEAL NOT IDEMPOTENT: state % -> %', st1, st2; end if;
  if ts1 is distinct from ts2 then
    raise exception 'REVEAL NOT IDEMPOTENT: revealed_at moved % -> %', ts1, ts2;
  end if;
  raise notice 'TEST 3 reveal replay is a no-op (state=%, % items, timestamps unmoved): PASS', st1, n;
end $$;

-- TEST 4: anon must not read any item row. The table is write-only for a contributor.
do $$
declare leaked int;
begin
  begin
    set local role anon;
    select count(*) into leaked from public.item;
    if leaked > 0 then raise exception 'RLS LEAK: anon read % item rows', leaked; end if;
    raise notice 'TEST 4 anon reads 0 item rows: PASS';
  exception when insufficient_privilege then
    raise notice 'TEST 4 anon denied item at GRANT level (stronger): PASS';
  end;
end $$;
reset role;

-- TEST 5: an authenticated user with no matching person row must read nothing.
do $$
declare leaked int;
begin
  begin
    set local role authenticated;
    set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000000ff","role":"authenticated"}';
    select count(*) into leaked from public.item;
    if leaked > 0 then raise exception 'RLS LEAK: stranger read % item rows', leaked; end if;
    raise notice 'TEST 5 authenticated stranger reads 0 item rows: PASS';
  exception when insufficient_privilege then
    raise notice 'TEST 5 stranger denied at GRANT level: PASS';
  end;
end $$;
reset role;

-- TEST 6: RLS enabled on every content table.
do $$
declare bad text;
begin
  select string_agg(c.relname, ', ') into bad
    from pg_class c join pg_namespace n on n.oid=c.relnamespace
   where n.nspname='public' and c.relkind='r' and not c.relrowsecurity
     and c.relname in ('item','vault','media_object','relationship','surfacing_rule',
                       'surfacing_event','collection','collection_link','person','tombstone');
  if bad is not null then raise exception 'RLS NOT ENABLED on: %', bad; end if;
  raise notice 'TEST 6 RLS enabled on all content tables: PASS';
end $$;

-- TEST 7: the sync cursor index exists on item — without it the delta pull table-scans.
do $$
declare ok boolean;
begin
  select exists(select 1 from pg_indexes where schemaname='public' and tablename='item'
                and indexdef like '%vault_id%updated_at%id%') into ok;
  if not ok then raise exception 'MISSING (vault_id, updated_at, id) index on item'; end if;
  raise notice 'TEST 7 sync cursor index present on item: PASS';
end $$;

-- TEST 8: collection_link stores only a hash, never the secret (TECH.md 6).
do $$
declare has_hash boolean; has_secret boolean;
begin
  select count(*) filter (where attname like '%hash%') > 0,
         count(*) filter (where attname in ('token','secret','plaintext')) > 0
    into has_hash, has_secret
    from pg_attribute where attrelid='public.collection_link'::regclass and attnum>0;
  if not has_hash then raise exception 'collection_link has no hash column'; end if;
  if has_secret then raise exception 'collection_link STORES THE SECRET'; end if;
  raise notice 'TEST 8 collection_link stores hash only, no secret: PASS';
end $$;
