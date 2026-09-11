#!/usr/bin/env bash
#
# The SQL verification suite against the LOCAL Supabase stack — `make db-test`.
#
# Resets the database first (the tests mutate seed state), then runs every
# supabase/tests/[!_]*.sql and decides, per file, whether it passed. The previous
# incarnation of this target grepped for NOTICE|ERROR and exited 0 no matter
# what — a suite that structurally cannot fail is decoration, and TECH.md §7.1
# says the reveal deserves more coverage than anything else in the system.
#
# A file passes only when ALL of these hold:
#
#   1. psql exited 0 with ON_ERROR_STOP, so no statement raised;
#   2. no ERROR line appears in its output;
#   3. every TEST label declared in the source reported PASS — where "declared"
#      means the file contains a `raise notice 'TEST <label> ... PASS'` (some
#      tests report PASS from either of two branches; both carry the same
#      label, so labels are counted, not lines);
#   4. no test reported SKIPPED. With the seed applied nothing should skip, and
#      a skipped reveal test is a reveal that was not tested.
#
# Exits non-zero if any file fails. Output is the NOTICE lines, prefix stripped,
# so it reads the way it always did.
#
# Env:  DB_URL   override the connection string (default: the local stack's)

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DB_URL="${DB_URL:-postgresql://postgres:postgres@127.0.0.1:54322/postgres}"

if ! (cd "$ROOT" && supabase db reset >/dev/null 2>&1); then
  echo "local stack not running — make db-up" >&2
  exit 1
fi

# Portable across BSD and GNU mktemp — see gen-types.sh.
OUT="$(mktemp "${TMPDIR:-/tmp}/av-db-test.XXXXXX")"
trap 'rm -f "$OUT"' EXIT

# `TEST 3a PASS: ...`, `TEST 1 stamp ...: PASS`, `TEST 12 ... : PASS` all yield
# the label between `TEST ` and the next space. Sorted unique.
labels_with_pass() {
  grep -oE "TEST [A-Za-z0-9]+[^']*PASS" "$1" 2>/dev/null \
    | sed -E 's/^TEST ([A-Za-z0-9]+).*/\1/' | sort -u
}

failed=0
total=0

for f in "$ROOT"/supabase/tests/*.sql; do
  case "$(basename -- "$f")" in _*) continue ;; esac
  total=$((total + 1))
  echo "--- ${f#"$ROOT"/}"

  psql "$DB_URL" -v ON_ERROR_STOP=1 -q -f "$f" >"$OUT" 2>&1
  status=$?

  # What the humans read: the NOTICE lines, and any ERROR verbatim.
  sed -nE 's/^psql:[^ ]*: NOTICE:  //p; /ERROR/p' "$OUT"

  problems=()
  [ "$status" -eq 0 ] || problems+=("psql exited $status")
  grep -q "ERROR" "$OUT" && problems+=("ERROR in output")
  grep -q "SKIPPED" "$OUT" && problems+=("a test was SKIPPED")

  expected="$(labels_with_pass "$f")"
  actual="$(labels_with_pass "$OUT")"
  missing="$(comm -23 <(printf '%s\n' "$expected") <(printf '%s\n' "$actual") | tr '\n' ' ')"
  [ -z "${missing// /}" ] || problems+=("no PASS for TEST ${missing}")

  n_expected="$(printf '%s\n' "$expected" | grep -c .)"
  [ "$n_expected" -gt 0 ] || problems+=("declares no TEST ... PASS notices")

  if [ "${#problems[@]}" -gt 0 ]; then
    failed=$((failed + 1))
    printf 'FAILED %s: %s\n' "${f#"$ROOT"/}" "$(IFS='; '; echo "${problems[*]}")"
  else
    echo "ok (${n_expected} tests)"
  fi
done

echo
if [ "$failed" -ne 0 ]; then
  echo "$failed of $total test file(s) FAILED"
  exit 1
fi
echo "all $total test files passed"
