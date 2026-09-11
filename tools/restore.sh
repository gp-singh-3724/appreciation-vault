#!/usr/bin/env bash
#
# restore.sh — an unrestored backup is not a backup.
#
# This script exists to be run on an ordinary Tuesday, not only on the worst day
# of the project. Its default mode restores the newest backup into a scratch
# database, proves every assertion the backup recorded about itself, and then
# throws the scratch database away. That is a nightly test, and it is the only
# thing that distinguishes a backup from a file.
#
# ── The three modes ───────────────────────────────────────────────────────────
#
#   tools/restore.sh                     verify. Scratch database, dropped after.
#   tools/restore.sh --keep              verify, and leave the database to poke at.
#   tools/restore.sh --into-url <URL>    restore FOR REAL, into a database you name.
#
# The third refuses to run without --i-mean-it, because the argument to it is a
# connection string and a connection string is very easy to paste wrong.
#
# ── What is verified ──────────────────────────────────────────────────────────
#
# Everything in the backup's own probe.tsv — written by backup.sh at dump time
# and shipped inside the backup, so this works with the source database gone,
# which is the only situation a restore ever happens in. That is:
#
#   * row counts, per table, exact
#   * the identity map: auth.users and auth.identities, exact. Nothing in
#     `public` references auth.identities, so without this a restore that lost
#     every OAuth provider link would still pass
#   * RLS enabled per table — a restore that loses RLS has opened every vault
#   * policy, trigger, constraint and index counts per table
#   * the routine inventory with SECURITY DEFINER flags
#   * THE EXECUTE GRANT ON EVERY ROUTINE, including PUBLIC
#
# That last one is not decoration. `mark_collection_paid` is service_role ONLY
# and PUBLIC being able to execute it was a real vulnerability. PostgreSQL's
# default ACL for a function is EXECUTE TO PUBLIC, so a restore that drops ACLs
# reopens it silently, in a database nobody is watching, on the day everybody is
# panicking. If that assertion fails this script fails, loudly, and names it.
#
# ── The restore order, which is not obvious ───────────────────────────────────
#
# `public.person.auth_user_id` references `auth.users(id)`. pg_restore adds
# foreign keys in the post-data section, so if the identity rows are not present
# by then, adding that constraint fails and the restored database has no working
# sign-in. So the order is:
#
#   1. auth schema and auth.uid()      — RLS policies in pre-data call it
#   2. identity.sql                     — auth.users, auth.identities, and rows
#   3. pg_restore --section=pre-data    — tables, functions, policies
#   4. pg_restore --section=data        — every row
#   5. pg_restore --section=post-data   — indexes, constraints, foreign keys
#
# Doing 2 after 5 is the mistake that looks like it worked.
#
# ── Environment ───────────────────────────────────────────────────────────────
#
#   AV_DB_URL          the cluster to create the scratch database on. Falls
#                      back to the local Supabase stack.
#   AV_BACKUP_DIR      where backups live. Default ./.backups
#
set -Eeuo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/_common.sh"

readonly ROOT="$(repo_root)"

readonly C_GREEN=$'\033[32m'
readonly C_YELLOW=$'\033[33m'

pass() { printf '  %s✓%s %s\n' "$C_GREEN" "$C_OFF" "$*"; }
warn() { printf '  %s!%s %s\n' "$C_YELLOW" "$C_OFF" "$*"; }
fail() { printf '  %s✗%s %s\n' "$C_RED" "$C_OFF" "$*"; }

# ─────────────────────────────────────────────────────────────────────────────
# Arguments
# ─────────────────────────────────────────────────────────────────────────────
FROM=""
INTO_URL=""
KEEP=0
I_MEAN_IT=0

while (( $# > 0 )); do
  case "$1" in
    --from)      FROM="${2:?--from needs a backup directory}"; shift 2 ;;
    --into-url)  INTO_URL="${2:?--into-url needs a connection string}"; shift 2 ;;
    --keep)      KEEP=1; shift ;;
    --i-mean-it) I_MEAN_IT=1; shift ;;
    # The header IS the manual, so --help prints it rather than a second,
    # divergent copy. Bounded by `set -Eeuo`, so it cannot spill into code.
    -h|--help)   sed -n "2,$(( $(grep -n '^set -Eeuo' "${BASH_SOURCE[0]}" | cut -d: -f1) - 1 ))p" \
                  "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *)           die "unknown argument: $1" ;;
  esac
done

if [[ -n "$INTO_URL" && $I_MEAN_IT -eq 0 ]]; then
  die 'refusing to restore into a database you named without --i-mean-it.
     A real restore overwrites a real database. Read the target twice, then
     add --i-mean-it. To verify a backup instead, drop --into-url entirely.'
fi

# ─────────────────────────────────────────────────────────────────────────────
# Locate the backup
# ─────────────────────────────────────────────────────────────────────────────
if [[ -z "$FROM" ]]; then
  FROM="${AV_BACKUP_DIR:-$ROOT/.backups}/latest"
fi
[[ -d "$FROM" ]] || die "no backup at $FROM
     Take one first:  tools/backup.sh"
FROM="$(cd "$FROM" && pwd -P)"

for artefact in manifest.json db.dump identity.sql probe.sql probe.tsv SHA256SUMS; do
  [[ -f "$FROM/$artefact" ]] || die "$FROM is missing $artefact — not a complete backup"
done

FORMAT="$(sed -n 's/.*"format": *"\([^"]*\)".*/\1/p' "$FROM/manifest.json" | head -n1)"
[[ "$FORMAT" == 'appreciation-vault/backup@1' ]] \
  || die "unknown backup format: ${FORMAT:-<none>}"

STAMP="$(sed -n 's/.*"stamp": *"\([^"]*\)".*/\1/p' "$FROM/manifest.json" | head -n1)"
SERVER_MAJOR="$(sed -n 's/.*"server_major": *\([0-9]*\).*/\1/p' "$FROM/manifest.json" | head -n1)"

printf '\n  restoring %s\n  from      %s\n\n' "$STAMP" "$FROM"

# ── Integrity, before anything is trusted ────────────────────────────────────
#
# A corrupted dump that restores 90% of the rows is worse than one that will not
# open, because the second failure is obvious and the first is not.
if ( cd "$FROM" && shasum -a 256 --quiet --check SHA256SUMS >/dev/null 2>&1 ); then
  pass "checksums match ($(grep -c . "$FROM/SHA256SUMS") files)"
else
  ( cd "$FROM" && shasum -a 256 --check SHA256SUMS 2>&1 | grep -v ': OK$' || true ) >&2
  die 'SHA256SUMS does not match. This backup is damaged; do not restore it.'
fi

# ─────────────────────────────────────────────────────────────────────────────
# Client selection. A client older than its server cannot restore its dump.
# ─────────────────────────────────────────────────────────────────────────────
av_pg_bin() {
  local want_major="$1" name="$2" candidate major
  for candidate in \
    "/opt/homebrew/opt/postgresql@${want_major}/bin/$name" \
    "/usr/local/opt/postgresql@${want_major}/bin/$name" \
    "/opt/homebrew/opt/libpq/bin/$name" \
    "$(command -v "$name" 2>/dev/null || true)"; do
    [[ -x "$candidate" ]] || continue
    major="$("$candidate" --version | sed -n 's/.* \([0-9][0-9]*\)\..*/\1/p')"
    [[ -n "$major" ]] || continue
    (( major >= want_major )) && { printf '%s\n' "$candidate"; return 0; }
  done
  die "no \`$name\` of PostgreSQL $want_major or newer on this machine.
     This backup came from a PostgreSQL $want_major server.
     Install one:  brew install postgresql@${want_major}"
}

PG_RESTORE="$(av_pg_bin "$SERVER_MAJOR" pg_restore)"
PSQL="$(av_pg_bin "$SERVER_MAJOR" psql)"

# ─────────────────────────────────────────────────────────────────────────────
# Decide the target
# ─────────────────────────────────────────────────────────────────────────────
SCRATCH_DB=""
ADMIN_URL=""
if [[ -n "$INTO_URL" ]]; then
  TARGET_URL="$INTO_URL"
  warn "restoring FOR REAL into the database named by --into-url"
else
  ADMIN_URL="${AV_DB_URL:-}"
  if [[ -z "$ADMIN_URL" ]]; then
    supabase_env
    ADMIN_URL="$SB_DB_URL"
    note 'AV_DB_URL unset — using the local Supabase stack'
  fi

  # A scratch name that cannot collide with anything a human would create, and
  # is obviously disposable to anyone who finds it in \l at 3am.
  SCRATCH_DB="av_restore_$(date -u +%Y%m%d%H%M%S)_$$"
  "$PSQL" "$ADMIN_URL" -X -q -v ON_ERROR_STOP=1 \
    -c "create database \"$SCRATCH_DB\"" >/dev/null
  pass "scratch database $SCRATCH_DB created"

  # Rewrite the path component of the admin URL, leaving credentials and query
  # parameters alone. Reconstructing the URL from parts would drop sslmode.
  TARGET_URL="$(printf '%s' "$ADMIN_URL" \
    | sed -E "s#^([^?]*/)[^/?]*(\\?.*)?\$#\\1${SCRATCH_DB}\\2#")"

fi

# One EXIT trap for the whole script. The scratch database is dropped unless
# --keep; the log directory survives a failure, because a failed restore is
# exactly when somebody wants to read the logs.
# Portable across BSD and GNU mktemp — see gen-types.sh.
LOGDIR="$(mktemp -d "${TMPDIR:-/tmp}/av-restore.XXXXXX")"
VERDICT=1

on_exit() {
  if [[ -n "$SCRATCH_DB" ]]; then
    if (( KEEP )); then
      warn "keeping $SCRATCH_DB (--keep). Drop it with:"
      printf '      psql "%s" -c '\''drop database "%s"'\''\n' "$ADMIN_URL" "$SCRATCH_DB"
    else
      "$PSQL" "$ADMIN_URL" -X -q \
        -c "drop database if exists \"$SCRATCH_DB\" with (force)" >/dev/null 2>&1 || true
    fi
  fi
  if (( VERDICT == 0 )); then
    rm -rf "$LOGDIR"
  else
    printf '  logs kept at %s\n\n' "$LOGDIR" >&2
  fi
}
trap on_exit EXIT

# ─────────────────────────────────────────────────────────────────────────────
# 1. auth — the schema, the roles, and auth.uid()
#
# RLS policies restored in pre-data call auth.uid(), so it has to exist before
# they are created; a missing function makes CREATE POLICY fail and the table
# comes back with RLS on and no policies, which fails closed but is still a
# restore that lost something.
#
# On a real Supabase project all of this is already there and this block is a
# no-op. On a scratch database it is a stand-in, and it is a STAND-IN: it does
# not verify a JWT and it is not a security boundary. It exists so the
# structural assertions below have something to be asserted against.
# ─────────────────────────────────────────────────────────────────────────────
"$PSQL" "$TARGET_URL" -X -q -v ON_ERROR_STOP=1 <<'SQL' >/dev/null
create schema if not exists auth;

do $$
begin
  -- Only if absent: on a real project GoTrue owns this and it must not be
  -- replaced by a stand-in that always returns null.
  if to_regprocedure('auth.uid()') is null then
    create function auth.uid() returns uuid language sql stable as
      $f$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $f$;
  end if;
  if to_regprocedure('auth.role()') is null then
    create function auth.role() returns text language sql stable as
      $f$ select nullif(current_setting('request.jwt.claim.role', true), '') $f$;
  end if;
end
$$;

-- The GRANTs inside db.dump name these roles. A bare cluster has none of them,
-- and a GRANT to a role that does not exist is a hard error mid-restore.
do $$
declare
  r text;
begin
  foreach r in array array['anon', 'authenticated', 'service_role'] loop
    if not exists (select 1 from pg_roles where rolname = r) then
      begin
        execute format('create role %I nologin noinherit', r);
      exception when insufficient_privilege then
        raise notice 'cannot create role % — GRANTs naming it will be skipped', r;
      end;
    end if;
  end loop;
end
$$;
SQL
pass 'auth schema, auth.uid() and the three Supabase roles are present'

# ─────────────────────────────────────────────────────────────────────────────
# 2. Identity, BEFORE post-data adds person.auth_user_id's foreign key.
#
# On a real Supabase project auth.users already exists with rows in it and the
# CREATE TABLE statements in identity.sql will fail harmlessly; the INSERTs are
# what matter, and a conflicting insert there is a genuine problem worth
# stopping for. So this runs without ON_ERROR_STOP and the errors are counted
# and reported rather than swallowed.
#
# The count below is NOT a verdict — it is a number with nothing to compare it
# to, which is what this step used to print a green tick for. The verdict is in
# section 6, against the counts the backup recorded at dump time.
# ─────────────────────────────────────────────────────────────────────────────
IDENTITY_ERRORS="$("$PSQL" "$TARGET_URL" -X -q -f "$FROM/identity.sql" 2>&1 \
                     | grep -c '^ERROR' || true)"
IDENTITY_ROWS="$("$PSQL" "$TARGET_URL" -X -q -A -t \
                   -c 'select count(*) from auth.users' 2>/dev/null || echo 0)"
note "identity.sql replayed: $IDENTITY_ROWS auth user(s) in the target, $IDENTITY_ERRORS error(s)"

# ─────────────────────────────────────────────────────────────────────────────
# 3-5. The application, in sections.
#
# pg_restore's errors are triaged rather than ignored. Three are expected on
# every restore into a database `postgres` does not own outright, and each is
# genuinely harmless:
#
#   schema "public" already exists            the target has one already
#   permission denied to change default privileges
#   must be able to SET ROLE "supabase_admin" ownership of a Supabase schema
#
# Anything else fails this script. `--exit-on-error` is deliberately NOT used:
# it would stop at the first benign one and leave a half-restored database,
# which is the outcome this whole file exists to prevent.
# ─────────────────────────────────────────────────────────────────────────────
restore_section() {
  local section="$1" log="$2" unexpected
  "$PG_RESTORE" --dbname="$TARGET_URL" --section="$section" \
    --no-owner "$FROM/db.dump" > "$log" 2>&1 || true

  unexpected="$(grep '^pg_restore: error' "$log" \
    | grep -v 'schema "public" already exists' \
    | grep -v 'permission denied to change default privileges' \
    | grep -v 'must be able to SET ROLE' \
    | grep -v 'already exists' || true)"

  if [[ -n "$unexpected" ]]; then
    fail "pg_restore --section=$section reported errors that are not benign:"
    printf '%s\n' "$unexpected" | head -20 >&2
    return 1
  fi
  return 0
}

RESTORE_OK=1
for section in pre-data data post-data; do
  if restore_section "$section" "$LOGDIR/$section.log"; then
    pass "pg_restore --section=$section"
  else
    RESTORE_OK=0
  fi
done
(( RESTORE_OK )) || die "the restore did not complete. Logs: $LOGDIR"

# ─────────────────────────────────────────────────────────────────────────────
# 6. Prove it.
#
# The probe from inside the backup, run against the restored database, diffed
# against the answers recorded when the backup was taken.
# ─────────────────────────────────────────────────────────────────────────────
ACTUAL="$LOGDIR/probe.actual.tsv"
"$PSQL" "$TARGET_URL" -X -q -A -t -F $'\t' -v ON_ERROR_STOP=1 \
  -o "$ACTUAL" -f "$FROM/probe.sql"

printf '\n  verification\n\n'

DIFF="$LOGDIR/probe.diff"
# Sorted on both sides because psql's ORDER BY is collation-dependent and the
# two databases need not share a collation.
if diff <(LC_ALL=C sort "$FROM/probe.tsv") <(LC_ALL=C sort "$ACTUAL") > "$DIFF"; then
  MISMATCHES=0
else
  MISMATCHES="$(grep -c '^[<>]' "$DIFF" || true)"
fi

EXPECTED_N="$(grep -c . "$FROM/probe.tsv" || true)"
ACTUAL_N="$(grep -c . "$ACTUAL" || true)"

# Row counts get their own report, because they are the number a human wants.
ROW_FAILURES=0
while IFS=$'\t' read -r key want; do
  table="${key#rows.}"
  got="$(grep -F "$(printf 'rows.%s\t' "$table")" "$ACTUAL" | cut -f2 || true)"
  if [[ "$got" != "$want" ]]; then
    fail "$table: expected $want rows, restored ${got:-<table missing>}"
    ROW_FAILURES=$(( ROW_FAILURES + 1 ))
  fi
done < <(grep '^rows\.' "$FROM/probe.tsv")

ROW_TOTAL="$(awk -F'\t' '/^rows\./ { total += $2 } END { print total + 0 }' "$FROM/probe.tsv")"
ROW_TABLES="$(grep -c '^rows\.' "$FROM/probe.tsv" || true)"
if (( ROW_FAILURES == 0 )); then
  pass "row counts match on all $ROW_TABLES tables ($ROW_TOTAL rows)"
fi

# ── The identity map, asserted rather than announced ─────────────────────────
#
# "every message and nobody who can sign in" is the specific failure backup.sh
# exists to prevent, and it used to be the one thing here with no expected
# value: identity.sql is replayed WITHOUT ON_ERROR_STOP, its errors were
# downgraded to a warning, and the script then printed the number of auth users
# it found — a number, not a check.
#
# `public.person.auth_user_id` catches wholly-lost `auth.users` rows by accident
# when post-data adds its foreign key. NOTHING in `public` references
# `auth.identities`. So GoTrue schema drift that makes those INSERTs fail on a
# real restore into a fresh project (§4.4) takes every OAuth user's provider
# link with it, and every other assertion in this script still passes.
#
# backup.sh now records both counts in the probe, so a shortfall is fatal here,
# by name.
IDENTITY_FAILURES=0
IDENTITY_ASSERTED="$(grep -cE '^identity\.auth\.(users|identities)' "$FROM/probe.tsv" || true)"
while IFS=$'\t' read -r key want; do
  got="$(grep -F "$(printf '%s\t' "$key")" "$ACTUAL" | cut -f2 | head -n1 || true)"
  if [[ "$got" == "$want" ]]; then
    continue
  fi
  if [[ -z "$got" || "$got" == 'MISSING' ]]; then
    fail "IDENTITY: ${key#identity.} is not there at all after the restore"
  elif [[ "$want" =~ ^[0-9]+$ && "$got" =~ ^[0-9]+$ ]] && (( got < want )); then
    fail "IDENTITY: ${key#identity.} expected $want row(s), restored $got — that many people cannot sign in"
  else
    # More rows than the backup held is not a shortfall, but it is not this
    # backup either: a target that already had users, or a live signup.
    fail "IDENTITY: ${key#identity.} expected $want row(s), restored $got"
  fi
  IDENTITY_FAILURES=$(( IDENTITY_FAILURES + 1 ))
done < <(grep -E '^identity\.auth\.(users|identities)' "$FROM/probe.tsv")

if (( IDENTITY_ASSERTED == 0 )); then
  warn 'this backup records no auth.users / auth.identities count, so the
    identity map cannot be verified. Take a fresh backup before trusting it.'
elif (( IDENTITY_FAILURES == 0 )); then
  pass "identity map intact: $IDENTITY_ROWS auth user(s) and every provider link, as recorded"
fi

# identity.sql is replayed without ON_ERROR_STOP because its CREATE TABLEs fail
# harmlessly against a project that already owns `auth`. That is only tolerable
# while the counts above prove the INSERTs landed. An error the counts cannot
# account for is a failure, not a warning.
if (( IDENTITY_ERRORS > 0 )); then
  if (( IDENTITY_FAILURES > 0 || IDENTITY_ASSERTED == 0 )); then
    fail "identity.sql reported $IDENTITY_ERRORS error(s) and the identity map is not proven"
    IDENTITY_FAILURES=$(( IDENTITY_FAILURES + 1 ))
  else
    warn "identity.sql reported $IDENTITY_ERRORS error(s) — expected when auth.users already exists; the counts above prove the rows landed anyway"
  fi
fi

# The payment gate, called out by name. STRATEGY.md §3 and
# supabase/tests/03_free_scheduling.sql: mark_collection_paid is service_role ONLY.
# This is the assertion most likely to be quietly broken by a restore, because
# PostgreSQL's default function ACL is EXECUTE TO PUBLIC.
GATE_FAILURES=0
while IFS=$'\t' read -r key want; do
  got="$(grep -F "$(printf '%s\t' "$key")" "$ACTUAL" | cut -f2 || true)"
  if [[ "$got" != "$want" ]]; then
    fail "PAYMENT GATE: $key expected $want, restored ${got:-<missing>}"
    GATE_FAILURES=$(( GATE_FAILURES + 1 ))
  fi
done < <(grep '^grant\..*mark_collection_paid' "$FROM/probe.tsv")
if (( GATE_FAILURES == 0 )); then
  pass 'mark_collection_paid is service_role only (PUBLIC, anon, authenticated all denied)'
fi

# RLS, separately, for the same reason.
RLS_OFF="$(awk -F'\t' '/^rls\.public\./ && $2 == "false" { print $1 }' "$ACTUAL" || true)"
if [[ -n "$RLS_OFF" ]]; then
  # app.heartbeat and app.scheduled_jobs legitimately have no RLS — they live
  # outside `public` and PostgREST never sees them. A `public` table with RLS
  # off is a different matter.
  fail 'row-level security is OFF on a public table after restore:'
  printf '%s\n' "$RLS_OFF" >&2
else
  pass "row-level security enabled on every public table"
fi

if (( MISMATCHES == 0 )); then
  pass "all $EXPECTED_N probe assertions reproduced exactly"
else
  fail "$MISMATCHES probe assertion(s) differ (expected $EXPECTED_N, got $ACTUAL_N):"
  head -40 "$DIFF" >&2
fi

# ─────────────────────────────────────────────────────────────────────────────
# 7. Media
#
# Counted, not opened. The manifest records how many objects the backup holds;
# a mirror that has silently stopped copying shows up here as a zero, months
# before anyone tries to open a photo.
# ─────────────────────────────────────────────────────────────────────────────
# WHERE the objects are is a property of the backup, not of its directory
# listing, so it is read from manifest.json's `object_store` rather than guessed
# from filesystem shape. Guessing was a real bug: an `r2` backup keeps its
# objects in R2 and only the manifest locally, and testing `-d media/` first
# counted an empty directory as zero objects against a manifest saying N —
# every R2 restore failing verification forever, on a check nobody would then
# believe. The manifest is consulted first in every branch for the same reason.
MEDIA_EXPECTED="$(sed -n 's/.*"objects": *\([0-9]*\).*/\1/p' "$FROM/manifest.json" | head -n1)"
OBJECT_STORE="$(sed -n 's/.*"object_store": *"\([^"]*\)".*/\1/p' "$FROM/manifest.json" | head -n1)"
MEDIA_WHERE=''
case "${OBJECT_STORE:-local}" in
  r2)
    [[ -f "$FROM/media.manifest.tsv" ]] || die \
      'manifest.json says object_store=r2 but there is no media.manifest.tsv.
     The objects live in the backup bucket and this file is the only record of
     which ones. Without it the media half of this backup cannot be verified.'
    MEDIA_ACTUAL="$(grep -c . "$FROM/media.manifest.tsv" || true)"
    MEDIA_WHERE=' in R2, per media.manifest.tsv'
    ;;
  *)
    if [[ -f "$FROM/media.manifest.tsv" ]]; then
      MEDIA_ACTUAL="$(grep -c . "$FROM/media.manifest.tsv" || true)"
      MEDIA_WHERE=' per media.manifest.tsv'
    elif [[ -d "$FROM/media" ]]; then
      MEDIA_ACTUAL="$(find "$FROM/media" -type f | wc -l | tr -d ' ')"
      MEDIA_WHERE=' mirrored into media/'
    else
      MEDIA_ACTUAL=0
    fi
    ;;
esac
if [[ "$MEDIA_ACTUAL" == "${MEDIA_EXPECTED:-0}" ]]; then
  pass "media: $MEDIA_ACTUAL object(s) present${MEDIA_WHERE}, as recorded"
else
  fail "media: manifest says ${MEDIA_EXPECTED:-0} object(s), found ${MEDIA_ACTUAL}${MEDIA_WHERE}"
  MISMATCHES=$(( MISMATCHES + 1 ))
fi

# ─────────────────────────────────────────────────────────────────────────────
# Verdict
# ─────────────────────────────────────────────────────────────────────────────
printf '\n'
if (( MISMATCHES == 0 && ROW_FAILURES == 0 && GATE_FAILURES == 0 && IDENTITY_FAILURES == 0 )) \
   && [[ -z "$RLS_OFF" ]]; then
  printf '  %sRESTORE VERIFIED%s  %s · %s rows across %s tables · %s assertions\n\n' \
    "$C_GREEN" "$C_OFF" "$STAMP" "$ROW_TOTAL" "$ROW_TABLES" "$EXPECTED_N"
  VERDICT=0
  exit 0
fi

printf '  %sRESTORE NOT VERIFIED%s  %s\n\n' "$C_RED" "$C_OFF" "$STAMP"
exit 1
