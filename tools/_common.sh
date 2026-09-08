#!/usr/bin/env bash
# Shared helpers for tools/*.sh. Source it; do not run it.
#
# Everything here fails loudly. A generator that quietly emits an empty file is
# worse than one that does not run: the empty file gets committed, the next
# `tsc` passes against a schema that does not exist, and the mistake surfaces as
# a 404 in production.

set -Eeuo pipefail

readonly C_RED=$'\033[31m'
readonly C_DIM=$'\033[2m'
readonly C_OFF=$'\033[0m'

die() {
  printf '%s✗ %s%s\n' "$C_RED" "$*" "$C_OFF" >&2
  exit 1
}

note() {
  printf '%s  %s%s\n' "$C_DIM" "$*" "$C_OFF" >&2
}

repo_root() {
  cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd
}

require_cmd() {
  local cmd="$1" hint="${2-}"
  command -v "$cmd" >/dev/null 2>&1 || die "\`$cmd\` is not on PATH.${hint:+ $hint}"
}

# ── local Supabase stack ──────────────────────────────────────────────────────

# Populates SB_API_URL, SB_DB_URL, SB_SERVICE_ROLE_KEY from `supabase status`.
# Fails if the CLI is missing or the stack is not running — never guesses.
supabase_env() {
  require_cmd supabase 'Install it with: brew install supabase/tap/supabase'

  local status
  if ! status="$(supabase status -o env 2>&1)"; then
    printf '%s\n' "$status" >&2
    die "the local Supabase stack is not running.
     Start it with:  make db-up
     (that starts colima first; Docker must be running for the local stack)"
  fi

  SB_API_URL="$(status_value "$status" API_URL)"
  SB_DB_URL="$(status_value "$status" DB_URL)"
  SB_SERVICE_ROLE_KEY="$(status_value "$status" SERVICE_ROLE_KEY)"
  [[ -n "$SB_SERVICE_ROLE_KEY" ]] || SB_SERVICE_ROLE_KEY="$(status_value "$status" SECRET_KEY)"

  [[ -n "$SB_API_URL" ]] || die 'supabase status reported no API_URL'
  [[ -n "$SB_DB_URL" ]] || die 'supabase status reported no DB_URL'
  [[ -n "$SB_SERVICE_ROLE_KEY" ]] || die 'supabase status reported no SERVICE_ROLE_KEY'

  export SB_API_URL SB_DB_URL SB_SERVICE_ROLE_KEY
}

# `supabase status -o env` emits KEY="value" lines. Parsed, not eval'd.
status_value() {
  local blob="$1" key="$2"
  printf '%s\n' "$blob" \
    | sed -n "s/^${key}=\"\{0,1\}\(.*\)/\1/p" \
    | sed 's/"$//' \
    | head -n1
}

# ── read-only SQL ─────────────────────────────────────────────────────────────
#
# Used only for introspection (pg_enum, information_schema). The application
# writes no SQL from outside supabase/migrations — see worker/src/db/contract.ts.
#
# Prefers a local psql; falls back to the one inside the supabase_db container so
# that a machine without libpq still works.
pg_query() {
  local sql="$1"
  if command -v psql >/dev/null 2>&1; then
    psql "$SB_DB_URL" --no-align --tuples-only --quiet --no-psqlrc -c "$sql"
    return
  fi

  command -v docker >/dev/null 2>&1 \
    || die 'neither `psql` nor `docker` is available; cannot introspect the database.
     Install one:  brew install libpq  (then link psql)'

  local container
  container="$(docker ps --filter 'name=supabase_db' --format '{{.Names}}' | head -n1)"
  [[ -n "$container" ]] || die 'no running supabase_db container found (is `make db-up` done?)'

  docker exec -i "$container" \
    psql -U postgres -d postgres --no-align --tuples-only --quiet --no-psqlrc -c "$sql"
}

# ── JSON ──────────────────────────────────────────────────────────────────────
#
# node, not jq: node is pinned by .node-version and jq is not a dependency of
# this repo. Reads stdin, pretty-prints to stdout, and exits non-zero on invalid
# JSON so a truncated response can never be committed as a fixture.
json_pretty() {
  require_cmd node
  node -e '
    let raw = "";
    process.stdin.setEncoding("utf8");
    process.stdin.on("data", (chunk) => { raw += chunk; });
    process.stdin.on("end", () => {
      if (raw.trim() === "") { console.error("empty response"); process.exit(1); }
      let parsed;
      try { parsed = JSON.parse(raw); }
      catch (e) { console.error("invalid JSON: " + e.message); process.exit(1); }
      process.stdout.write(JSON.stringify(parsed, null, 2) + "\n");
    });
  '
}
