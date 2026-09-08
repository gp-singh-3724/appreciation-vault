#!/bin/sh
# ============================================================================
# supabase/tests/run.sh — apply every migration and the seed to a THROWAWAY
# PostgreSQL cluster, run supabase/tests/*.sql against it, then destroy it.
#
# Why this exists rather than `supabase test db`: Docker/colima is not running
# on the development machine, so the Supabase stack cannot be started, and
# without some way to execute SQL these migrations would ship on inspection
# alone. TECH.md §7.1 says the reveal deserves more test coverage than any other
# part of the system; that is not satisfiable by reading.
#
# What this DOES cover: schema, constraints, triggers, functions, RLS policies
# and column GRANTs, exercised under SET ROLE anon / authenticated with a shim
# auth.uid() (see _shim.sql).
# What it does NOT cover, and cannot: real GoTrue JWTs, PostgREST's view of
# these grants, storage, and pg_cron. Those need the Docker stack.
#
# Usage:  supabase/tests/run.sh            # all of supabase/tests/*.sql
#         supabase/tests/run.sh 0001*.sql  # one file
#
# Exits non-zero on the first failed assertion (psql ON_ERROR_STOP).
# ============================================================================
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
supa=$(dirname -- "$here")

# Homebrew keg-only PostgreSQL first (the same 17.x the cloud project runs, and
# the one config.toml pins with major_version = 17), then whatever is on PATH.
if [ -x /opt/homebrew/opt/postgresql@17/bin/initdb ]; then
  PGBIN=/opt/homebrew/opt/postgresql@17/bin
elif command -v initdb >/dev/null 2>&1; then
  PGBIN=$(dirname -- "$(command -v initdb)")
else
  echo "run.sh: no PostgreSQL found." >&2
  echo "  brew install postgresql@17   # or start Docker and use supabase test db" >&2
  exit 127
fi

PGPORT=${PGPORT:-55432}
workdir=$(mktemp -d "${TMPDIR:-/tmp}/av-pgtest.XXXXXX")

cleanup() {
  "$PGBIN/pg_ctl" -D "$workdir/data" -m immediate stop >/dev/null 2>&1 || true
  rm -rf "$workdir"
}
trap cleanup EXIT INT TERM

# The socket directory is disabled and the server listens on loopback only: a
# unix socket path under $TMPDIR routinely exceeds the 103-byte sun_path limit.
"$PGBIN/initdb" -D "$workdir/data" -U postgres -A trust --no-locale -E UTF8 >/dev/null
"$PGBIN/pg_ctl" -D "$workdir/data" -l "$workdir/pg.log" -w \
  -o "-p $PGPORT -c listen_addresses=127.0.0.1 -c unix_socket_directories=''" \
  start >/dev/null

"$PGBIN/psql" -h 127.0.0.1 -p "$PGPORT" -U postgres -d postgres -q \
  -v ON_ERROR_STOP=1 -c 'create database av' >/dev/null

run_file() {
  "$PGBIN/psql" -h 127.0.0.1 -p "$PGPORT" -U postgres -d av \
                -v ON_ERROR_STOP=1 -q -f "$1"
}

echo "postgres  $("$PGBIN/postgres" --version | awk '{print $3}')  (throwaway, port $PGPORT)"

run_file "$here/_shim.sql" >/dev/null
for m in "$supa"/migrations/*.sql; do
  run_file "$m" >/dev/null
  echo "applied   $(basename -- "$m")"
done
run_file "$supa/seed.sql" >/dev/null
echo "applied   seed.sql"
echo

if [ "$#" -gt 0 ]; then
  set -- "$@"
else
  set -- "$here"/[0-9]*.sql
fi

failed=0
for t in "$@"; do
  case "$t" in
    /*) tf=$t ;;
     *) tf=$here/$t ;;
  esac
  echo "--- $(basename -- "$tf")"
  # Captured to a file rather than piped straight into sed: in a pipeline the
  # shell reports SED's status, so a failing assertion would exit 0 and this
  # whole harness would be decorative. `set -e` is suspended for the same
  # reason — every file must run even after one of them fails.
  set +e
  run_file "$tf" >"$workdir/out" 2>&1
  status=$?
  set -e
  # NOTICE carries the per-assertion PASS lines; strip psql's file:line prefix.
  sed 's|^psql:[^ ]*: NOTICE:  ||; s|^psql:[^ ]*: ERROR:  |FAILED: |' "$workdir/out"
  [ "$status" -eq 0 ] || failed=$((failed + 1))
done

echo
if [ "$failed" -ne 0 ]; then
  echo "$failed test file(s) FAILED"
  exit 1
fi
echo "all test files passed"
