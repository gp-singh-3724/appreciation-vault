-- ============================================================================
-- _shim.sql — the smallest possible stand-in for the parts of Supabase the
--             migrations depend on, so that they can be applied to a bare
--             PostgreSQL 17 cluster with no Docker.
--
-- This exists because Docker/colima is not running on the development machine
-- and `supabase start` therefore cannot be used. It is NOT loaded when the real
-- stack is up: `supabase db reset` provides schema auth, auth.users and a real
-- auth.uid() reading the verified JWT. Nothing here is ever applied to a
-- deployed project — run.sh loads it into a throwaway cluster it also destroys.
--
-- What it deliberately does NOT model: GoTrue's real auth.users columns, JWT
-- verification, PostgREST's view of the GRANTs, and the storage schema. Tests
-- that depend on any of those cannot be written here and must wait for Docker.
-- ============================================================================

create schema if not exists auth;

create table if not exists auth.users (
  id    uuid primary key,
  email text
);

-- The real auth.uid() reads the verified JWT. Here it reads the same GUC that
-- PostgREST sets from the token, so a test switches identity with
--   select set_config('request.jwt.claim.sub', '<uuid>', false);
create or replace function auth.uid() returns uuid
language sql
stable
as $$
  select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;

grant usage  on schema auth to public;
grant select on auth.users  to public;
