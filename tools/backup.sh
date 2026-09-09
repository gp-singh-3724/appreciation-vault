#!/usr/bin/env bash
#
# backup.sh — the backup that survives the provider itself.
#
# TECH.md §7.0, gotcha 3: "No automated backups on free. Unacceptable for a
# product promising durability (C3). Free fix: nightly pg_dump plus an R2 media
# sync into a SEPARATE bucket."
#
# C3 says durability is the product promise, not ops hygiene. So this script is
# written to the standard that implies:
#
#   * It fails loudly and leaves nothing half-written. A backup directory is
#     assembled under a `.partial` name and renamed into place only once every
#     artefact is present and checksummed. `latest` never points at a torso.
#   * It writes down what it captured, so `restore.sh` can prove a restore is
#     complete WITHOUT the source database — which is the only situation in
#     which anyone will ever actually run it.
#   * It captures the identity map, not just the vaults. `person.auth_user_id`
#     references `auth.users(id)`; a dump of `public` alone restores every
#     message and nobody who can sign in to read them. That is the specific
#     mistake this file exists to not make.
#   * It captures ACLs. `mark_collection_paid` is service_role only, and that
#     was a real vulnerability when PUBLIC could execute it. `--no-acl` would
#     restore it with PostgreSQL's default of EXECUTE TO PUBLIC and quietly
#     reintroduce the hole. restore.sh asserts the ACL survived.
#
# ── What is captured ──────────────────────────────────────────────────────────
#
#   db.dump        pg_dump -Fc of schemas `public` and `app`, WITH ACLs.
#                  Everything the product owns: vaults, items, media rows,
#                  collections, the scheduler queue and the heartbeat.
#   identity.sql   auth.users + auth.identities, structure and rows, as
#                  column-INSERTs so it survives a GoTrue schema bump.
#                  CONTAINS EMAIL ADDRESSES. See the privacy note below.
#   roles.sql      pg_dumpall --roles-only --no-role-passwords, best effort —
#                  a bare cluster needs anon/authenticated/service_role to
#                  exist before the GRANTs in db.dump can be replayed.
#   probe.sql      the verification query, SHIPPED INSIDE THE BACKUP so that
#   probe.tsv      restore.sh can prove a restore with the source gone, and so
#                  that tool and backup can never drift apart. Row counts, RLS
#                  flags, policy/trigger/constraint/index counts, the routine
#                  inventory, the EXECUTE grant on every routine, and the size
#                  of the identity map so a restore that loses it cannot pass.
#   rowcounts.tsv  every table in public+app with its row count, at dump time.
#   media/         the object mirror, or media.manifest.tsv when the object
#                  store is remote. See av_object_sync below.
#   manifest.json  what this backup is, what it came from, what is in it.
#   SHA256SUMS     over all of the above.
#
# ── What is deliberately NOT captured ─────────────────────────────────────────
#
# The rest of the Supabase-managed schemas — storage, realtime, graphql,
# supabase_functions, vault, pgbouncer, extensions. Restoring them needs
# supabase_admin and they are re-provisioned by any new project, so carrying
# them turns a restore into a fight with someone else's migrations. Verified
# here: a whole-database dump produces 106 restore errors against a fresh
# database as `postgres`; the public+app dump produces 7, all benign or
# repaired by restore.sh.
#
# ── Privacy ───────────────────────────────────────────────────────────────────
#
# TECH.md §6: no message content in logs, ever. Nothing here prints a row, a
# body, a display name, or an email address. The console output is counts,
# byte sizes and file names, and the file names are fixed strings — never
# derived from anything a person wrote. Media object keys are content-free by
# construction (web/src/lib/server/media/tickets.ts: "No original filename,
# ever"), so mirroring them is safe.
#
# identity.sql is the one artefact holding personal data (email addresses, and
# password hashes for any account that has one). The backup bucket is private,
# has no public access, and is separate from the media bucket. Treat it as
# production data, because it is.
#
# ── Usage ─────────────────────────────────────────────────────────────────────
#
#   tools/backup.sh                       # nightly: dump + media sync + prune
#   tools/backup.sh --out /var/backups/av
#   tools/backup.sh --no-media            # database only
#   tools/backup.sh --keep 30
#
# ── Environment ───────────────────────────────────────────────────────────────
#
#   AV_DB_URL          Postgres connection string. Falls back to the local
#                      Supabase stack via `supabase status`.
#   AV_BACKUP_DIR      Where backups live. Default ./.backups, which `.gitignore`
#                      covers. If the target is inside this git work tree and
#                      git is NOT ignoring it, this script refuses to run —
#                      identity.sql is credentials and `git add -A` is forever.
#   AV_BACKUP_KEEP     How many to retain. Default 14.
#   AV_OBJECT_STORE    `local` (default) or `r2`. See av_object_sync.
#   AV_MEDIA_DIR       local store: the directory that stands in for the media
#                      bucket. Default ./.media
#   AV_R2_*            r2 store: see av_object_sync. NO CREDENTIALS EXIST YET.
#
set -Eeuo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/_common.sh"

readonly ROOT="$(repo_root)"

# ─────────────────────────────────────────────────────────────────────────────
# The object store. ONE function, two implementations.
#
# There is no R2 account, no bucket and no credential on this machine, and
# inventing a plausible-looking API response would be worse than useless — it
# would make an untested path look tested. So the boundary is drawn here, at a
# single function with a filesystem implementation that genuinely runs and a
# remote implementation that refuses to pretend.
#
#   av_object_sync <dest_dir>
#
# Mirrors the media bucket into <dest_dir>, and echoes two numbers on stdout:
# "<objects> <bytes>". Nothing else may talk to the object store.
#
# ── local (default, development) ──────────────────────────────────────────────
# Copies $AV_MEDIA_DIR into the backup. Real, runs, and is what the tests use.
#
# ── r2 (production) ───────────────────────────────────────────────────────────
# TECH.md §7.0: "an R2 media sync into a SEPARATE bucket". Separate is the whole
# point — a backup inside the bucket it is backing up is not a backup. The
# implementation is `rclone sync` between two remotes because R2 is S3-shaped
# and rclone does server-side copy within a Cloudflare account, so the objects
# never traverse this machine and egress stays zero (C2).
#
# INTEGRATION POINT — this is the only thing standing between here and a
# working production backup:
#
#   AV_R2_ACCOUNT_ID        Cloudflare account id
#   AV_R2_ACCESS_KEY_ID     R2 S3 API credentials with read on the media bucket
#   AV_R2_SECRET_ACCESS_KEY and write on the backup bucket
#   AV_R2_MEDIA_BUCKET      the live media bucket (read only)
#   AV_R2_BACKUP_BUCKET     the backup bucket. MUST be a different bucket, and
#                           should be in a different region/jurisdiction.
#
# STATUS: NOT VERIFIED. No R2 account exists, so this branch has never been run
# against a real endpoint. It is typed out in full rather than left as a TODO so
# that the day the credentials exist, the change is `AV_OBJECT_STORE=r2` and
# five secrets — not a design.
# ─────────────────────────────────────────────────────────────────────────────
av_object_sync() {
  local dest="$1"
  local store="${AV_OBJECT_STORE:-local}"

  case "$store" in
    local) av_object_sync_local "$dest" ;;
    r2)    av_object_sync_r2 "$dest" ;;
    *)     die "AV_OBJECT_STORE=$store is not a known object store (local|r2)" ;;
  esac
}

av_object_sync_local() {
  local dest="$1"
  local src="${AV_MEDIA_DIR:-$ROOT/.media}"

  mkdir -p "$dest"
  if [[ ! -d "$src" ]]; then
    note "object store: local, $src does not exist — no media to mirror"
    printf '0 0\n'
    return 0
  fi

  # -a preserves times so an unchanged object is not rewritten; --delete makes
  # this a mirror rather than an accumulator, which is what "sync" means and
  # what keeps the backup bucket the same size as the live one.
  if command -v rsync >/dev/null 2>&1; then
    rsync -a --delete "$src/" "$dest/"
  else
    rm -rf "${dest:?}/"
    mkdir -p "$dest"
    # cp -R of an empty directory is fine; the find guard avoids a glob error.
    if find "$src" -mindepth 1 -maxdepth 1 -print -quit | grep -q .; then
      cp -R "$src"/. "$dest"/
    fi
  fi

  local objects bytes
  objects="$(find "$dest" -type f | wc -l | tr -d ' ')"
  # `find -exec wc -c` prints a "total" line only when there is more than one
  # file, so it is summed rather than tail-read.
  bytes="$(find "$dest" -type f -exec wc -c {} \; 2>/dev/null \
             | awk '{ total += $1 } END { print total + 0 }')"
  printf '%s %s\n' "$objects" "${bytes:-0}"
}

av_object_sync_r2() {
  local dest="$1"

  require_cmd rclone 'Install it with: brew install rclone'
  local missing=()
  for var in AV_R2_ACCOUNT_ID AV_R2_ACCESS_KEY_ID AV_R2_SECRET_ACCESS_KEY \
             AV_R2_MEDIA_BUCKET AV_R2_BACKUP_BUCKET; do
    [[ -n "${!var:-}" ]] || missing+=("$var")
  done
  if (( ${#missing[@]} > 0 )); then
    die "AV_OBJECT_STORE=r2 but ${missing[*]} ${#missing[@]} is/are unset.
     No R2 account exists for this project yet — see the header of this file.
     Use AV_OBJECT_STORE=local for development."
  fi
  [[ "$AV_R2_MEDIA_BUCKET" != "$AV_R2_BACKUP_BUCKET" ]] \
    || die 'AV_R2_BACKUP_BUCKET must not be AV_R2_MEDIA_BUCKET.
     A copy inside the bucket it is backing up is not a backup (TECH.md §7.0).'

  # One remote definition, passed on the command line so no rclone.conf and no
  # credential ever touches this disk.
  local -a remote=(
    --config /dev/null
    --s3-provider Cloudflare
    --s3-endpoint "https://${AV_R2_ACCOUNT_ID}.r2.cloudflarestorage.com"
    --s3-access-key-id "$AV_R2_ACCESS_KEY_ID"
    --s3-secret-access-key "$AV_R2_SECRET_ACCESS_KEY"
    --s3-no-check-bucket
  )

  local stamp
  stamp="$(basename "$(dirname "$dest")")"

  # Server-side within the account: bytes never leave Cloudflare, so egress
  # stays zero. The destination is prefixed by the backup stamp so a corrupted
  # live bucket cannot propagate over last night's good copy.
  note "object store: r2, ${AV_R2_MEDIA_BUCKET} -> ${AV_R2_BACKUP_BUCKET}/${stamp} (UNVERIFIED PATH)"
  rclone "${remote[@]}" sync \
    ":s3:${AV_R2_MEDIA_BUCKET}" \
    ":s3:${AV_R2_BACKUP_BUCKET}/${stamp}" \
    --stats-one-line --checksum

  # The manifest is the object list, not the objects: they stay in R2. Keys are
  # content-free by construction, so this file carries no message content.
  #
  # NOTE: $dest is deliberately NOT created. An empty `media/` directory here is
  # not harmless decoration — restore.sh decides how to count media from the
  # shape of the backup, and an empty directory beside a full manifest counts as
  # zero objects against a manifest that says N. That is a permanently failing
  # nightly restore test from the day production is switched on, which is worse
  # than no test at all: it trains whoever is on call to ignore the one alarm
  # that says the backup is bad. The r2 backup holds a manifest and no media
  # directory, and restore.sh reads it that way.
  local manifest
  manifest="$(dirname "$dest")/media.manifest.tsv"
  rclone "${remote[@]}" lsf --format "ps" --separator $'\t' \
    ":s3:${AV_R2_BACKUP_BUCKET}/${stamp}" > "$manifest"

  awk -F'\t' '{ objects++; bytes += $2 } END { print objects + 0, bytes + 0 }' \
    "$manifest"
}

# ─────────────────────────────────────────────────────────────────────────────
# Postgres client selection.
#
# pg_dump refuses to dump a server newer than itself, and this repo's default
# `pg_dump` on PATH is 16.15 against a 17.6 server. Rather than fail with
# libpq's rather cryptic message at 2am, find a client of the right vintage.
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
     The server is $want_major and a client may not be older than its server.
     Install one:  brew install postgresql@${want_major}"
}

# The server's major version, or empty if it cannot be reached at all.
av_server_major() {
  psql "$1" -X -q -A -t -c 'show server_version_num' 2>/dev/null \
    | awk '{ printf "%d\n", $1 / 10000 }'
}

# ─────────────────────────────────────────────────────────────────────────────
# Arguments
# ─────────────────────────────────────────────────────────────────────────────
OUT_DIR="${AV_BACKUP_DIR:-$ROOT/.backups}"
KEEP="${AV_BACKUP_KEEP:-14}"
DO_MEDIA=1

while (( $# > 0 )); do
  case "$1" in
    --out)      OUT_DIR="${2:?--out needs a directory}"; shift 2 ;;
    --keep)     KEEP="${2:?--keep needs a number}"; shift 2 ;;
    --no-media) DO_MEDIA=0; shift ;;
    # The header IS the manual, so --help prints it rather than a second,
    # divergent copy. Bounded by `set -Eeuo`, so it cannot spill into code.
    -h|--help)  sed -n "2,$(( $(grep -n '^set -Eeuo' "${BASH_SOURCE[0]}" | cut -d: -f1) - 1 ))p" \
                  "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *)          die "unknown argument: $1" ;;
  esac
done

[[ "$KEEP" =~ ^[0-9]+$ ]] || die "--keep must be a number, got: $KEEP"

# ─────────────────────────────────────────────────────────────────────────────
# Where a backup may be written.
#
# The default output directory is inside the repository, and identity.sql is
# email addresses and GoTrue password hashes. One `tools/backup.sh` followed by
# one `git add -A` puts every user's credentials into version control, where
# they stay forever. `.gitignore` covers `.backups/` and `.media/` — but a
# `.gitignore` is a file somebody can edit and `--out` is an argument somebody
# can mistype, so the invariant is ASSERTED here rather than assumed: if the
# target is inside a git work tree, git must already be ignoring it.
#
# Outside a work tree — /var/backups/av, a mounted volume, the real production
# case — there is nothing to assert and nothing is asserted.
# ─────────────────────────────────────────────────────────────────────────────
av_assert_not_committable() {
  local dir="$1" probe top
  command -v git >/dev/null 2>&1 || return 0

  [[ "$dir" == /* ]] || dir="$PWD/$dir"

  # Ask git from the nearest EXISTING ancestor: the target usually does not
  # exist yet on the first run, which is exactly the run that matters.
  probe="$dir"
  while [[ ! -d "$probe" && "$probe" != "/" ]]; do
    probe="$(dirname "$probe")"
  done
  top="$(git -C "$probe" rev-parse --show-toplevel 2>/dev/null || true)"
  [[ -n "$top" ]] || return 0

  # The trailing slash is load-bearing. `.backups/` is a directory-only pattern
  # and git cannot know a path is a directory before the path exists, so
  # `check-ignore .backups` says "not ignored" while `check-ignore .backups/`
  # says "ignored". Verified both ways.
  if git -C "$top" check-ignore -q "${dir%/}/"; then
    return 0
  fi

  die "refusing to write a backup to $dir
     That path is inside the git work tree at $top, and git is NOT ignoring it.
     identity.sql holds email addresses and password hashes; one \`git add -A\`
     would commit them permanently.
     Fix it: add the directory to .gitignore, or point --out (or AV_BACKUP_DIR)
     somewhere outside the repository."
}

av_assert_not_committable "$OUT_DIR"
# The media stand-in is read, not written, but it is photos and it lives in the
# work tree by default, so it gets the same assertion.
if (( DO_MEDIA )) && [[ "${AV_OBJECT_STORE:-local}" == 'local' ]]; then
  av_assert_not_committable "${AV_MEDIA_DIR:-$ROOT/.media}"
fi

# ─────────────────────────────────────────────────────────────────────────────
# Connect
# ─────────────────────────────────────────────────────────────────────────────
require_cmd psql 'Install it with: brew install libpq'

DB_URL="${AV_DB_URL:-}"
if [[ -z "$DB_URL" ]]; then
  # Development convenience only. In production AV_DB_URL is a secret and the
  # Supabase CLI is not installed on whatever runs the nightly job.
  supabase_env
  DB_URL="$SB_DB_URL"
  note 'AV_DB_URL unset — using the local Supabase stack'
fi

SERVER_MAJOR="$(av_server_major "$DB_URL")"
[[ -n "$SERVER_MAJOR" ]] || die "cannot reach the database.
     Checked: \${AV_DB_URL} or \`supabase status\`."

PG_DUMP="$(av_pg_bin "$SERVER_MAJOR" pg_dump)"
PG_DUMPALL="$(av_pg_bin "$SERVER_MAJOR" pg_dumpall 2>/dev/null || true)"
note "server PostgreSQL $SERVER_MAJOR · pg_dump $("$PG_DUMP" --version | awk '{print $3}')"

# ─────────────────────────────────────────────────────────────────────────────
# Assemble
# ─────────────────────────────────────────────────────────────────────────────
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
FINAL="$OUT_DIR/$STAMP"
WORK="$OUT_DIR/.partial-$STAMP"

[[ -e "$FINAL" ]] && die "backup $STAMP already exists at $FINAL"
mkdir -p "$WORK"
# A failed backup must not leave a directory that looks like a backup.
trap 'rm -rf "$WORK"' ERR INT TERM

note "writing $FINAL"

# 1. The application: schemas public and app, WITH owners and ACLs.
#
# `--serializable-deferrable` is not free but it is correct: it waits for a
# snapshot in which the dump cannot see a serialization anomaly, so the
# scheduler's queue and the collections it points at can never be captured
# mid-transition. At pilot volume the wait is unmeasurable.
"$PG_DUMP" "$DB_URL" \
  --format=custom --compress=9 \
  --schema=public --schema=app \
  --serializable-deferrable \
  --file="$WORK/db.dump"

# 2. The identity map. Without it a restore has every message and nobody who
#    can sign in — see the header. Structure included so a scratch verification
#    restore has somewhere to put the rows; in a real Supabase restore the
#    project already owns `auth`, and restore.sh loads data only.
"$PG_DUMP" "$DB_URL" \
  --no-owner --no-acl --column-inserts \
  --table=auth.users --table=auth.identities \
  --file="$WORK/identity.sql"

# 3. Roles. Best effort: `postgres` on a hosted Supabase project is not a
#    superuser and may be refused. A missing roles.sql is survivable — a new
#    Supabase project provisions anon/authenticated/service_role itself — so
#    this warns rather than dies.
if [[ -n "$PG_DUMPALL" ]] \
   && "$PG_DUMPALL" "$DB_URL" --roles-only --no-role-passwords \
        > "$WORK/roles.sql" 2> "$WORK/.roles.err"; then
  rm -f "$WORK/.roles.err"
else
  note 'roles.sql could not be written (not a superuser?) — continuing without it'
  printf -- '-- pg_dumpall --roles-only was refused on this connection.\n' > "$WORK/roles.sql"
  rm -f "$WORK/.roles.err"
fi

# 4. The probe.
#
# This is the part that turns "we have a dump" into "we have a backup". It is
# a single key/value query describing everything a restore has to reproduce —
# row counts, RLS flags, policies, triggers, constraints, the routine
# inventory, the EXECUTE grant on every routine in `public`, and the row counts
# of `auth.users` and `auth.identities`.
#
# THE PROBE IS WRITTEN INTO THE BACKUP, not into restore.sh. Two reasons, and
# the second is the important one:
#
#   1. restore.sh can then verify a restore with no access to the source
#      database — which is the only circumstance in which anybody has ever run
#      a restore script.
#   2. The two can never drift. A backup taken in March is checked by March's
#      probe, so adding a table next month does not retroactively fail every
#      older backup, and removing a check from the tool cannot silently weaken
#      the verification of backups already on disk.
#
# The grant rows are why this is not decoration. `mark_collection_paid` is
# service_role ONLY, and PUBLIC being able to execute it was a real
# vulnerability. PostgreSQL's default ACL for a function is EXECUTE TO PUBLIC,
# so any restore that loses the ACL silently reopens it. The probe records
# `grant.public.mark_collection_paid(...).PUBLIC = false`, and restore.sh
# refuses a restore where that has become true.
cat > "$WORK/probe.sql" <<'SQL'
-- appreciation-vault backup probe. Key/value; every row must match after a
-- restore. Read by tools/restore.sh, which never edits it.
select key, value from (

  -- Row counts. Counted, never reltuples: a planner estimate would turn "the
  -- restore is complete" into "the restore is approximately complete".
  select 'rows.' || n.nspname || '.' || c.relname as key,
         (xpath('/row/c/text()',
                query_to_xml(format('select count(*) as c from %I.%I',
                                    n.nspname, c.relname), false, true, '')))[1]::text as value
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where c.relkind = 'r' and n.nspname in ('public', 'app')

  -- THE IDENTITY MAP. Two rows, and they are the reason this file is not just
  -- a schema diff.
  --
  -- `auth` is dumped separately (identity.sql) and restored separately, and
  -- every other assertion here is scoped to public+app — so without these two
  -- rows the identity map is the ONE artefact in the backup with no recorded
  -- expected value, and a restore that loaded zero of them would still print a
  -- green tick. `public.person.auth_user_id` catches wholly-lost `auth.users`
  -- rows by accident when post-data adds its foreign key; NOTHING in `public`
  -- references `auth.identities`, so a lost provider link is invisible to
  -- everything else in this query. That is exactly "every message and nobody
  -- who can sign in", which the header of backup.sh names as the specific
  -- mistake this file exists to not make.
  --
  -- Counts only. No address, no id, nothing derived from a person (TECH.md §6).
  -- Guarded by to_regclass so a target without an `auth` schema produces a
  -- diffable 'MISSING' rather than aborting the whole verification run.
  union all
  select 'identity.' || t.name,
         case when to_regclass(t.name) is null then 'MISSING'
              else (xpath('/row/c/text()',
                     query_to_xml(format('select count(*) as c from %s', t.name),
                                  false, true, '')))[1]::text
         end
    from (values ('auth.users'), ('auth.identities')) as t(name)

  -- Tenant isolation is enforced at the database (TECH.md §6), so a table that
  -- comes back with RLS off is a restore that has silently opened every vault.
  union all
  select 'rls.' || n.nspname || '.' || c.relname, c.relrowsecurity::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where c.relkind = 'r' and n.nspname in ('public', 'app')

  union all
  select 'policies.' || schemaname || '.' || tablename, count(*)::text
    from pg_policies where schemaname in ('public', 'app') group by 1

  -- app.stamp() is a trigger (TECH.md §5.1). A lost trigger is a lost cursor
  -- stamp is a permanently skipped message.
  union all
  select 'triggers.' || n.nspname || '.' || c.relname, count(*)::text
    from pg_trigger t
    join pg_class c on c.oid = t.tgrelid
    join pg_namespace n on n.oid = c.relnamespace
   where not t.tgisinternal and n.nspname in ('public', 'app')
   group by 1

  union all
  select 'constraints.' || n.nspname || '.' || c.relname, count(*)::text
    from pg_constraint k
    join pg_class c on c.oid = k.conrelid
    join pg_namespace n on n.oid = c.relnamespace
   where n.nspname in ('public', 'app')
   group by 1

  union all
  select 'indexes.' || n.nspname || '.' || c.relname, count(*)::text
    from pg_index i
    join pg_class c on c.oid = i.indrelid
    join pg_namespace n on n.oid = c.relnamespace
   where n.nspname in ('public', 'app')
   group by 1

  -- Identity arguments in the key, so an overload that fails to restore is a
  -- diff rather than a silent substitution. The value is SECURITY DEFINER,
  -- which is load-bearing for every RPC the contributor path calls.
  union all
  select 'routine.' || n.nspname || '.' || p.proname
         || '(' || pg_get_function_identity_arguments(p.oid) || ')',
         p.prosecdef::text
    from pg_proc p join pg_namespace n on n.oid = p.pronamespace
   where n.nspname in ('public', 'app')

  union all
  select 'enum.' || t.typname, count(*)::text
    from pg_type t
    join pg_enum e on e.enumtypid = t.oid
    join pg_namespace n on n.oid = t.typnamespace
   where n.nspname = 'public'
   group by 1

  -- THE PAYMENT GATE, and every other grant beside it.
  union all
  select 'grant.' || n.nspname || '.' || p.proname
         || '(' || pg_get_function_identity_arguments(p.oid) || ').' || r.rolname,
         has_function_privilege(r.rolname, p.oid, 'execute')::text
    from pg_proc p
    join pg_namespace n on n.oid = p.pronamespace
   cross join lateral (select rolname from pg_roles
                        where rolname in ('anon', 'authenticated', 'service_role')) r
   where n.nspname in ('public', 'app')

  -- has_function_privilege() cannot be asked about PUBLIC, and PUBLIC is
  -- exactly the case that matters: a function with a NULL proacl carries
  -- PostgreSQL's default of EXECUTE TO PUBLIC. acldefault() makes that default
  -- explicit so a dropped ACL shows up as `true` here instead of as nothing.
  union all
  select 'grant.' || n.nspname || '.' || p.proname
         || '(' || pg_get_function_identity_arguments(p.oid) || ').PUBLIC',
         (exists (select 1
                    from unnest(coalesce(p.proacl, acldefault('f', p.proowner))) a
                   where a::text ~ '^=[a-zA-Z*]*X'))::text
    from pg_proc p join pg_namespace n on n.oid = p.pronamespace
   where n.nspname in ('public', 'app')

) probe order by key;
SQL

psql "$DB_URL" -X -q -A -t -F $'\t' -v ON_ERROR_STOP=1 \
  -o "$WORK/probe.tsv" -f "$WORK/probe.sql"

grep '^rows\.' "$WORK/probe.tsv" | sed 's/^rows\.//' > "$WORK/rowcounts.tsv"

TABLE_COUNT="$(grep -c . "$WORK/rowcounts.tsv" || true)"
ROW_TOTAL="$(awk -F'\t' '{ total += $2 } END { print total + 0 }' "$WORK/rowcounts.tsv")"
PROBE_COUNT="$(grep -c . "$WORK/probe.tsv" || true)"

# The identity map's size, lifted out of the probe into the manifest so a human
# reading manifest.json sees it without running anything. The probe row is the
# assertion; this is the human-readable copy of the same number.
IDENTITY_USERS="$(awk -F'\t' '$1 == "identity.auth.users" { print $2 }' "$WORK/probe.tsv")"
IDENTITY_IDENTITIES="$(awk -F'\t' '$1 == "identity.auth.identities" { print $2 }' "$WORK/probe.tsv")"
[[ "$IDENTITY_USERS" != 'MISSING' && -n "$IDENTITY_USERS" ]] \
  || die "the probe found no auth.users table on the source.
     A backup without the identity map restores every message and nobody who
     can sign in to read them, so this is a hard stop rather than a warning."

# 5. Media.
MEDIA_OBJECTS=0
MEDIA_BYTES=0
if (( DO_MEDIA )); then
  read -r MEDIA_OBJECTS MEDIA_BYTES <<<"$(av_object_sync "$WORK/media")"
else
  note 'media sync skipped (--no-media)'
fi

# 6. Manifest, then checksums over everything including the manifest's inputs.
DB_BYTES="$(stat -f '%z' "$WORK/db.dump" 2>/dev/null || stat -c '%s' "$WORK/db.dump")"

require_cmd node
export AV_STAMP="$STAMP" AV_SERVER_MAJOR="$SERVER_MAJOR" AV_DB_BYTES="$DB_BYTES" \
       AV_ROW_TOTAL="$ROW_TOTAL" AV_MEDIA_OBJECTS="$MEDIA_OBJECTS" \
       AV_MEDIA_BYTES="$MEDIA_BYTES" AV_OBJECT_STORE="${AV_OBJECT_STORE:-local}" \
       AV_PROBE_COUNT="$PROBE_COUNT" \
       AV_IDENTITY_USERS="$IDENTITY_USERS" AV_IDENTITY_IDENTITIES="$IDENTITY_IDENTITIES"

node - "$WORK" <<'NODE' > "$WORK/manifest.json"
const fs = require('node:fs');
const dir = process.argv[2];
const env = process.env;
const counts = fs.readFileSync(`${dir}/rowcounts.tsv`, 'utf8')
  .split('\n').filter(Boolean)
  .map((line) => line.split('\t'))
  .reduce((acc, [table, rows]) => ({ ...acc, [table]: Number(rows) }), {});
process.stdout.write(JSON.stringify({
  format: 'appreciation-vault/backup@1',
  stamp: env.AV_STAMP,
  created_at: new Date().toISOString(),
  server_major: Number(env.AV_SERVER_MAJOR),
  schemas: ['public', 'app'],
  // Identity is captured separately and on purpose; see the header. The counts
  // are what restore.sh proves — a restore that loads fewer is a restore with
  // every message in it and people who cannot sign in.
  identity: {
    tables: ['auth.users', 'auth.identities'],
    format: 'column-inserts',
    users: Number(env.AV_IDENTITY_USERS),
    identities: Number(env.AV_IDENTITY_IDENTITIES),
  },
  object_store: env.AV_OBJECT_STORE || 'local',
  media: { objects: Number(env.AV_MEDIA_OBJECTS), bytes: Number(env.AV_MEDIA_BYTES) },
  db_dump_bytes: Number(env.AV_DB_BYTES),
  row_counts: counts,
  row_total: Number(env.AV_ROW_TOTAL),
  probe_assertions: Number(env.AV_PROBE_COUNT),
  // Read by restore.sh. Restoring an older format into a newer tool should
  // fail loudly rather than silently skip an artefact.
  artefacts: ['db.dump', 'identity.sql', 'roles.sql', 'rowcounts.tsv',
              'probe.sql', 'probe.tsv']
}, null, 2) + '\n');
NODE

(
  cd "$WORK"
  # Sorted so the file is reproducible; media is included because a media
  # object that rots in the bucket is a lost photo and nothing else notices.
  find . -type f ! -name SHA256SUMS -print0 \
    | sort -z \
    | xargs -0 shasum -a 256 > SHA256SUMS
)

# Atomic-enough: the rename is the commit.
mv "$WORK" "$FINAL"
trap - ERR INT TERM

ln -snf "$STAMP" "$OUT_DIR/latest"

# ─────────────────────────────────────────────────────────────────────────────
# Prune
# ─────────────────────────────────────────────────────────────────────────────
# bash 3.2 is what macOS ships and what this repo runs on, so no `mapfile`.
if (( KEEP > 0 )); then
  all=()
  while IFS= read -r line; do
    all+=("$line")
  done < <(find "$OUT_DIR" -mindepth 1 -maxdepth 1 -type d -name '[0-9]*T[0-9]*Z' | sort)
  if (( ${#all[@]} > KEEP )); then
    stale_count=$(( ${#all[@]} - KEEP ))
    for (( i = 0; i < stale_count; i++ )); do
      note "pruning $(basename "${all[$i]}")"
      rm -rf "${all[$i]}"
    done
  fi
fi

# ─────────────────────────────────────────────────────────────────────────────
# Report. Counts and sizes only — never a row, a name or an address.
# ─────────────────────────────────────────────────────────────────────────────
printf '\n  backup   %s\n' "$STAMP"
printf '  path     %s\n' "$FINAL"
printf '  tables   %s in public+app, %s rows\n' "$TABLE_COUNT" "$ROW_TOTAL"
printf '  identity %s auth users, %s provider links\n' \
  "$IDENTITY_USERS" "$IDENTITY_IDENTITIES"
printf '  probe    %s assertions\n' "$PROBE_COUNT"
printf '  db.dump  %s bytes\n' "$DB_BYTES"
printf '  media    %s objects, %s bytes (%s)\n' \
  "$MEDIA_OBJECTS" "$MEDIA_BYTES" "${AV_OBJECT_STORE:-local}"
printf '\n  verify it:  tools/restore.sh --from %s\n\n' "$FINAL"
