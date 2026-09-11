# Appreciation Vault — Runbook

**Audience:** whoever is holding the phone at 2am. Probably you, alone.
**Companions:** `TECH.md` §7.1 (the reveal scheduler), §7.0 (backups), §6 (security and privacy).
**Owns:** `tools/backup.sh`, `tools/restore.sh`, `web/src/lib/server/recovery/`.

This document is written to be *executed*, not read. Every command in it has been run against
the local stack; where something could not be run, it says so in that section rather than in a
footnote.

---

## 0. Four rules that hold on every page of this document

1. **Once a reveal is scheduled, it fires.** Nothing checked at firing time may stop it
   (`TECH.md` §7.1, `STRATEGY.md` §3). If you are ever tempted to add a precondition to the
   firing path — during an incident, for any reason — do not. A missed birthday is not
   recoverable. `app.execute_reveal()` is guarded by `state = 'scheduled'` and nothing else, and
   that must never change. *(Until 2026-09-11 this rule was phrased around payment; the product
   is now free and the rule stands on its own.)*
2. **No security-definer function is executable by `PUBLIC`, `anon` or `authenticated` unless
   it was granted on purpose.** PostgreSQL's default ACL for a function is `EXECUTE TO PUBLIC`,
   and that was once a real vulnerability here. The grant test in `supabase/tests/` enforces
   this for the whole class of functions and `tools/restore.sh` re-asserts it after every
   restore. Never grant it, never weaken the test to make something pass.
3. **Never select message content.** No `select body from item` in a support query, no message
   text in a log line, a ticket, a screenshot or a Slack paste. Every query in this document
   selects ids, states and timestamps on purpose. `web/src/lib/log.ts` throws in development if
   you try; there is nothing to stop you in `psql`, so the discipline is yours.
4. **Read-only first.** Every section starts with a query that changes nothing. Run it, decide,
   then act. The write commands are all guarded transitions, so replaying one is a no-op — but
   knowing what state you are in is still the whole job.

---

## 1. Which page is this?

| What you were told | Go to |
| --- | --- |
| `/health/reveal` is 503, or `needs_attention_count > 0` | §2 — a reveal is held for a human |
| `/health` is 503 `stale_heartbeat` or `never_beat`, or it has gone quiet | §3 — the scheduler stopped |
| Data is wrong, missing, or the database is gone | §4 — a restore |
| "I can't get into my account" | §5 — somebody is locked out |
| A birthday was missed and nobody paged you | §3 first, then §2. A dead worker produces a perfectly clean error rate |

If none of the above and nobody is affected right now: it is not 2am work. Go back to sleep.

### 1.1 What you need to hand

```sh
# The database. In production this is a secret; locally it is this.
export AV_DB_URL='postgresql://postgres:postgres@127.0.0.1:54322/postgres'

# The worker. ADMIN_TOKEN is what makes /health return numbers instead of a bare status.
export AV_WORKER='https://<worker-host>'
export AV_ADMIN_TOKEN='...'
```

A client at least as new as the server. The default `pg_dump`/`psql` on this machine is 16.x and
the server is 17.x, which fails with a confusing message; `tools/backup.sh` and
`tools/restore.sh` find a good one themselves, and for hand queries use
`/opt/homebrew/opt/postgresql@17/bin/psql`.

---

## 2. A reveal is held for a human

**Symptom:** `GET /health/reveal` returns 503 with `needs_attention_count` above zero, or a job
sits in `app.scheduled_jobs` with `state = 'needs_attention'` and `last_error = 'past_not_after'`.

**What has happened, exactly.** `TECH.md` §7.1 rule 3: `not_after` is the end of the recipient's
local day. A reveal arriving at 23:50 local is late but still a birthday. At 00:10 the next day it
is the *wrong day*, and firing it then is worse than holding it. So the job did not fire, it did
not fail, and it did not disappear — it stopped and asked for a person. That person is you.

**This is not an error. It is a design working.** Nothing is lost and nothing is broken. What is
needed is a judgement no code can make.

### 2.1 Look

```sql
select j.id            as job_id,
       j.dedupe_key,
       j.run_at,
       j.not_after,
       j.attempts,
       j.last_error,
       c.id            as collection_id,
       c.state         as collection_state,
       c.reveal_local_date,
       c.reveal_local_time,
       c.reveal_timezone,
       -- what the recipient's clock says right now
       (clock_timestamp() at time zone c.reveal_timezone)::date as their_today
  from app.scheduled_jobs j
  join public.collection c on c.id = (j.payload ->> 'collection_id')::uuid
 where j.job_type = 'reveal'          -- ALWAYS filter on job_type:
   and j.state = 'needs_attention'    -- `reveal` and `notify.reveal` share a dedupe_key
 order by j.not_after;
```

### 2.2 Decide — one question

> **In the recipient's timezone, is it still the day this was meant to land on?**

Compare `their_today` with `reveal_local_date`. That is the only question. Not how late it is, not
whose fault it is.

**Still the right day → release it (§2.3).** Late on the day is a birthday.

**The day has passed → do not fire it (§2.4).** A "happy birthday" arriving on the 14th for the
13th is worse than nothing: it tells the recipient that a machine forgot them, in front of
everyone who wrote. Move it, or talk to the organizer.

### 2.3 Release it

```sql
-- Idempotent and guarded: if it somehow already revealed, this succeeds having done nothing.
select app.execute_reveal('<collection_id>'::uuid);

-- Close the held job. Filter on job_type; notify.reveal carries the same dedupe_key.
update app.scheduled_jobs
   set state = 'done', last_error = 'released_by_operator', last_error_at = clock_timestamp()
 where job_type = 'reveal'
   and dedupe_key = 'collection:<collection_id>'
   and state = 'needs_attention';
```

`app.execute_reveal` also enqueues `notify.reveal`, so the recipient is told, and
`notify.moderation_outstanding` if the organizer had messages still unreviewed. You do not have
to do anything else.

*Verified on a scratch database:* a reveal job whose `not_after` had passed was swept to
`needs_attention` by one `app.tick()`, the collection stayed `scheduled` with nothing revealed,
`app.execute_reveal()` then revealed it, and a second call returned `already_revealed: true`
having changed nothing.

### 2.4 The day has passed — move it instead

Do not fire it. Move the intent and let the machinery do its job.

```sql
-- The organizer's decision, not yours: usually the next occurrence, sometimes today,
-- occasionally cancel. Ask them if there is any way to.
update public.collection
   set reveal_local_date = '<yyyy-mm-dd>'   -- in reveal_timezone
 where id = '<collection_id>'
   and state = 'scheduled';

-- Retire the held job, then re-arm from the new intent.
update app.scheduled_jobs
   set state = 'cancelled', last_error = 'rescheduled_by_operator'
 where job_type = 'reveal' and dedupe_key = 'collection:<collection_id>'
   and state = 'needs_attention';

select app.enqueue_job(
  'reveal',
  'collection:<collection_id>',
  (select reveal_at from public.collection where id = '<collection_id>'),
  (select ((reveal_local_date + 1)::timestamp at time zone reveal_timezone)
            - interval '1 microsecond'
     from public.collection where id = '<collection_id>'),
  jsonb_build_object('collection_id', '<collection_id>'::uuid));
```

The `cancelled` state is what frees the dedupe key: `scheduled_jobs_live_dedupe_idx` only covers
`pending`, `claimed` and `needs_attention`, so the new job can take the same key.

### 2.5 Then find out why

A held reveal means the worker did not run for at least the length of the recipient's evening.
That is §3, and it is the more serious problem. Do §2 first because somebody's birthday is on the
line, then do §3.

### 2.6 Incomplete moderation is never the cause

If someone tells you the reveal was held because the organizer had not finished reviewing:
that is not what happened. `TECH.md` §7.1 rule 4 and `app.execute_reveal` reveal what is
approved, tell the organizer about the rest, and let the birthday happen. Late approvals reveal
themselves the moment they are approved, through `t_item_reveal_late_approval`. Nothing here
needs your help.

---

## 3. The scheduler heartbeat has stopped

**Symptom:** `GET /health` returns 503 with `stale_heartbeat` or `never_beat`. Or — the case this
whole mechanism exists for — nothing at all is happening and no errors are being reported.

> `TECH.md` §7.1: "The heartbeat matters more than the error rate. A dead worker produces a
> perfectly clean error rate."

There are two independent beats and they fail differently:

- **The worker's cron** — `*/5 * * * *` in `worker/src/crons.ts`, deliberately *off* the queue it
  supervises, so a jammed queue cannot silence the alarm that would report it.
- **`app.record_heartbeat()`** — writes `app.heartbeat.last_ok_at` and enqueues its own next
  occurrence. That table is the ground truth.

### 3.1 Look

```sql
-- Ground truth. Older than ~15 minutes means nothing has run.
select name,
       last_ok_at,
       round(extract(epoch from clock_timestamp() - last_ok_at)) as age_seconds
  from app.heartbeat;

-- What the queue looks like. `pending` with a run_at in the past is work not being done.
select state,
       job_type,
       count(*),
       min(run_at) as earliest,
       count(*) filter (where run_at < clock_timestamp()) as overdue
  from app.scheduled_jobs
 group by 1, 2
 order by 1, 2;

-- Leases that outlived their worker. app.reap_leases() returns these to `pending`.
select id, job_type, lease_owner, lease_expires_at, attempts
  from app.scheduled_jobs
 where state = 'claimed' and lease_expires_at < clock_timestamp();
```

### 3.2 Triage, in order of how likely it is

| Reading | Cause | Do |
| --- | --- | --- |
| `app.heartbeat` is empty, or `age_seconds` is huge | The worker is not running at all | §3.3 |
| Heartbeat fresh, `pending` piling up with `overdue > 0` | The queue drain is failing while the heartbeat cron still succeeds | §3.4 |
| Rows stuck in `claimed`, leases expired | A worker died mid-batch | §3.5 |
| `/health` says `database_unreachable` | Supabase is down, or a free project has paused | §3.6 |

### 3.3 The worker is not running

```sh
# Does it answer at all?
curl -s -o /dev/null -w '%{http_code}\n' "$AV_WORKER/health"

# With the token, /health returns the numbers rather than a bare status.
curl -s -H "authorization: Bearer $AV_ADMIN_TOKEN" "$AV_WORKER/health"

# Drive one beat by hand. This is the same code path the cron takes.
curl -s -X POST -H "authorization: Bearer $AV_ADMIN_TOKEN" \
     -H 'content-type: application/json' \
     -d '{"cron":"*/5 * * * *"}' "$AV_WORKER/admin/run"

# Drain the queue by hand.
curl -s -X POST -H "authorization: Bearer $AV_ADMIN_TOKEN" \
     -H 'content-type: application/json' \
     -d '{"cron":"* * * * *"}' "$AV_WORKER/admin/run"
```

If the worker is unreachable, **the database can run its own jobs**. `app.tick()` executes
`reveal`, `heartbeat`, `maintenance.reap` and `maintenance.recompute_reveals` without any worker
at all — that is what `app.internal_job_types()` is for, and it is the reason a dead Cloudflare
deployment is an inconvenience rather than a missed birthday:

```sql
select app.tick('operator', 50);
```

Run it every minute from anywhere with a connection until the worker is back. `0004` also tries
to install a `pg_cron` entry doing exactly this; check whether you have one:

```sql
select jobname, schedule, active from cron.job;   -- errors if pg_cron is absent
```

### 3.4 The drain is failing but the heartbeat is not

Look at what is failing, without reading anything a person wrote:

```sql
select id, job_type, state, attempts, max_attempts, last_error, last_error_at
  from app.scheduled_jobs
 where state in ('failed', 'needs_attention')
 order by last_error_at desc nulls last
 limit 20;
```

`last_error` is a SQLSTATE or an error class, never `sqlerrm` — `app.tick()` records
`'sqlstate:' || sqlstate` precisely so a constraint violation cannot quote a row value into the
job table, and a row value can be message content. If you need more than a SQLSTATE, reproduce it
against a **restored scratch database** (§4), never by loosening that.

A job that has burned its `max_attempts` stops retrying. Once the cause is fixed:

```sql
update app.scheduled_jobs
   set state = 'pending', attempts = 0, lease_owner = null, lease_expires_at = null
 where id = <job_id> and state = 'failed';
```

### 3.5 Workers stuck in `claimed`

```sql
select app.reap_leases();   -- returns expired leases to `pending`; safe to run any time
```

`app.tick()` calls this first on every poll, so this is only ever needed when nothing is polling.

### 3.6 The database is unreachable

If the project is on the Supabase free tier, seven quiet days pause it — `TECH.md` §7.0 gotcha 1,
and the reason `CRON_NIGHTLY` runs `keepaliveJob`. Un-pause it in the Supabase dashboard, then run
§3.3's manual drain: everything that was due while it slept is still in the queue, still guarded,
and still idempotent. Reveals whose local day has passed will hold rather than fire — go to §2.

### 3.7 Before you go back to bed

```sql
select name, round(extract(epoch from clock_timestamp() - last_ok_at)) as age_seconds
  from app.heartbeat;                                   -- under 300
select count(*) from app.scheduled_jobs
 where state = 'pending' and run_at < clock_timestamp();  -- falling, ideally 0
select count(*) from app.scheduled_jobs where state = 'needs_attention';  -- 0, or §2
```

### 3.8 Alerting, so this page finds you

`TECH.md` §7.1: alert on the reveal scheduler **separately from everything else**. Two probes, two
destinations, and the second one wakes you up:

| Probe | Meaning | Threshold |
| --- | --- | --- |
| `GET /health` | anything is alive | 503 for 2 consecutive checks → notify |
| `GET /health/reveal` | a reveal needs a human | 503 **once** → page, day or night |

Do not merge them into one alert. `/health` flaps for boring reasons; `/health/reveal` never
fires unless a real birthday is waiting on a decision.

> **Known gap, and it is real.** Both endpoints call an `app.worker_health(p_now)` RPC that
> `worker/src/db/contract.ts` declares and no migration in `supabase/migrations/` defines yet. If
> `/health` returns `database_unreachable` while `psql` works fine, that is why: PostgREST is
> answering `PGRST202`. Until it lands, the SQL in §3.1 is the probe, and it works today.

---

## 4. A restore is needed

**Symptom:** data is missing or wrong, or the database is gone.

> `TECH.md` C3: "Durability is the product promise. Data loss is existential, not an incident."

Nightly backups come from `tools/backup.sh`. Read its header once, now, rather than at 2am — it
explains what is captured and, more usefully, what is deliberately not.

### 4.1 First: do not restore

A restore is almost never the fastest fix and it is always the most destructive. Ask:

- **Is this one row?** Read it out of a scratch restore and repair the live row by hand.
- **Is this one vault?** Same. Restore to scratch, copy the rows across.
- **Is the database actually gone?** Then, yes, §4.4.

The scratch restore in §4.3 is non-destructive and takes seconds. Do it first, every time.

### 4.2 Prove the backup before you trust it

```sh
tools/restore.sh --from .backups/latest
```

That restores into a throwaway database, replays the probe the backup shipped with itself,
and drops the database again. It checks:

- SHA-256 over every artefact
- exact row counts, per table
- **the identity map: `auth.users` and `auth.identities`, exact.** Nothing in `public` references
  `auth.identities`, so before this was recorded a restore could lose every OAuth provider link
  and still print a green tick — "every message and nobody who can sign in", which is the specific
  failure `tools/backup.sh` exists to prevent. A shortfall in either count fails the restore by
  name, and an error out of `identity.sql` that the counts cannot account for fails it too
- row-level security still enabled on every `public` table
- policy, trigger, constraint and index counts per table
- the routine inventory with its `SECURITY DEFINER` flags
- **the EXECUTE grant on every routine, including PUBLIC** — this is where the
  service_role-only perimeter (§0 rule 2) is re-asserted

*Measured on the local stack (2026-09-09):* 428 assertions across 17 tables reproduced exactly.
And it bites: a backup taken with `--no-acl` — the plausible "make the restore quieter" edit —
fails with 342 differing assertions, among them the service_role-only routines showing as
executable by `PUBLIC`, `anon` and `authenticated`. PostgreSQL's default ACL for a function is
`EXECUTE TO PUBLIC`, so a restore that drops ACLs silently reopens the vulnerability. That is the
check to never remove. *(The counts predate the removal of payments on 2026-09-11 and will
differ; the mechanism does not.)*

### 4.3 Restore to scratch and look

```sh
tools/restore.sh --from .backups/20260909T022927Z --keep
# prints the scratch database name; it survives so you can read it
```

Then read what you need out of it and repair the live row. Ids and timestamps, not bodies.

### 4.4 Restore for real

Only when the live database is gone or unusable.

```sh
# 1. A destination. On Supabase: create the project first, so it provisions
#    `auth`, `storage` and the anon/authenticated/service_role roles.
# 2. Restore. --i-mean-it is required, because the argument is a connection
#    string and a connection string is very easy to paste wrong.
tools/restore.sh --from .backups/latest \
                 --into-url 'postgresql://postgres:...@db.<ref>.supabase.co:5432/postgres' \
                 --i-mean-it
```

The order inside the script is not obvious and matters: `auth` and `auth.uid()` first (RLS
policies in pre-data call it), then the identity rows, then `pre-data`, `data`, `post-data`.
`public.person.auth_user_id` references `auth.users(id)` and pg_restore adds foreign keys in
post-data — load the identity rows after that and the constraint fails, leaving a database with
every message in it and nobody able to sign in. **That is the mistake that looks like it worked.**

Afterwards:

1. Re-check `tools/restore.sh`'s verification output. Especially the routine-grant lines.
2. Point the worker and the web app at the new database.
3. `select app.tick('operator', 100);` until the queue drains. Every job is a guarded transition,
   so nothing double-fires. Reveals whose local day has passed will hold — §2.
4. Media: the object mirror. `AV_OBJECT_STORE=local` copies a directory and is what runs today.
   `AV_OBJECT_STORE=r2` is written in full and **has never been run** — there is no R2 account, no
   bucket and no credential for this project. See §6.2.

### 4.5 Test the restore on an ordinary Tuesday

`tools/restore.sh` with no arguments is a nightly test. Run it on a schedule beside the backup.
An unrestored backup is not a backup — it is a file with a hopeful name.

---

## 5. Someone is locked out

**Symptom:** "I can't get into my account." Sometimes: "my mother died and her messages are in
there."

> `TECH.md` §7: "Support — and it is the worst kind. Someone locked out of a vault containing
> messages from a person who has died is not a normal ticket."

Treat it as the highest-consequence ticket in the product, because it is. Take your time and be
kind. The vault is not going anywhere: nothing in this product deletes a vault.

Design and SQL: `web/src/lib/server/recovery/schema.sql`. Read it before your first ticket.

### 5.1 The shape of every one of these

Identity is a three-link chain: `auth.users` (GoTrue) → `person.auth_user_id` →
`vault.owner_person_id`. **Every lockout is the same fault — the middle link points at an auth
user the person cannot reach, or at nothing at all.** There is one repair,
`app.adopt_person()`, and two ways to earn it.

### 5.2 Send them the self-service path first

Almost always it ends here, and it ends without you touching anything:

1. **They have their recovery code.** Sign in with *any* address they can reach today — a brand
   new one is fine — then go to `/o/account/recover` and redeem it. That account becomes their
   old one, with everything in it.
2. **They never signed in, and somebody ran a collection for them.** The organizer goes to
   `/o/account/handover`, mints a handover code, and gives it to them. They sign in and redeem it
   at `/o/account/claim`.
3. **They still have their mailbox and just cannot get a link.** Ordinary sign-in problem: check
   Resend's delivery log for a bounce, and check SPF/DKIM/DMARC on the sending domain
   (`TECH.md` §7.2, job 3). Do not go further down this page.

Being asked to sign in when you are locked out reads like a joke. It is not, and it is worth
saying out loud to them: the mailbox is only transport for a session. **The code is what proves
the vault is theirs.** That is what makes the two factors independent — losing the mailbox costs
nothing if they kept the code.

### 5.3 They have neither

This is the hard one. Be honest early: without a recovery code and without the mailbox, there is
no cryptographic proof of ownership left, and what remains is human judgement about circumstantial
evidence. Do not promise an outcome in the first reply.

**Look, without reading anything.**

```sql
-- Support lookup by address. This reads an email address, which is inherent to the job.
-- It reads NO message content, and it must stay that way.
select p.id                     as person_id,
       p.display_name,
       p.timezone,
       u.id                     as auth_user_id,
       u.email_confirmed_at,
       u.last_sign_in_at,
       v.id                     as vault_id,
       (select count(*) from public.item i where i.vault_id = v.id)          as items,
       (select count(*) from public.relationship r where r.vault_id = v.id)  as contributors
  from public.person p
  left join auth.users u   on u.id = p.auth_user_id
  left join public.vault v on v.owner_person_id = p.id
 where lower(u.email) = lower('<address>');

-- Everything that has ever happened to their account's bindings.
-- Ids and reasons only, by design — no address, no name, no content.
select kind, occurred_at, actor_auth_user_id, prior_auth_user_id
  from public.recovery_event
 where person_id = '<person_id>'
 order by occurred_at desc;
```

**Corroborate, from facts you can see without opening anything:**

- who organised the collections that filled the vault (`collection.organizer_person_id`) — the
  organizer knows who the recipient is and can vouch for them;
- which contributors are attached (`relationship`), and whether the person can name several of
  them and roughly when they wrote;
- `person.timezone`, `locale`, `created_at`;
- whether they can produce the original collection link, or a screenshot of the reveal.

Do not use anything from inside a message as a challenge question. It would mean reading it.

**If you are satisfied — the deliberate, logged repair.** As `service_role`:

```sql
-- 1. They sign in with an address they control now. That gives them a fresh,
--    EMPTY person and vault. Get that auth user's id from them or from auth.users.
-- 2. Bind their real person row to it. `true` allows displacing the unreachable
--    auth user; that displaced id is written to recovery_event.prior_auth_user_id.
select set_config('request.jwt.claim.sub', '<their_new_auth_user_id>', false);
select app.adopt_person('<person_id>'::uuid, 'code_redeemed', true);
```

Expect `{"ok": true, "reason": "adopted", ...}`. Two refusals you may see:

- `account_not_empty` — the account they signed in with already holds a vault with content. **The
  operation refuses, and it is right to.** Merging two histories is destructive and irreversible,
  and this product's whole promise is that nothing is lost. Have them sign in with an address they
  have not used here before and repeat.
- `claimed_by_other` — only possible via `claim_vault`, which may never displace. If a *recovery*
  needs to displace, that is the `true` above.

**Then, immediately, in the same conversation:** send them to `/o/account/code` and get a
recovery code saved. The ticket is not closed until there is one.

*Verified end to end on a scratch database:* a code minted by
`web/src/lib/server/recovery/code.ts`, hashed and issued, then redeemed from a different auth
user — the vault and all ten of its items moved to the new account, the empty person and vault
created by the sign-in were released rather than deleted (see §6.4), the displacement was written
to `recovery_event`, and replaying the redemption returned `no_such_code`.

Also verified, because the emptiness check used to be a hand-written list and the list was wrong:
an account whose vault held **one photo and nothing else** was accepted as empty and the photo was
cascaded away. The check is now generated from `pg_constraint` — every single-column foreign key
in `public` pointing at `vault` or `person`, fourteen of them against the old five — so a table
added next year is covered the day its foreign key is written. Confirmed on a scratch database
carrying 0001–0006 plus `schema.sql`: a lone `media_object` row now returns `account_not_empty`
and the row survives; so does a lone `tombstone`. An unspent recovery code on the *caller's* own
account does not block them, which it must not — revoking a code marks it revoked, it does not
remove the row, so anything else would lock somebody out permanently.

### 5.4 What you must not say

Somebody in the middle of this will ask whether you can read their messages. The honest answer,
and the only one allowed (`TECH.md` §6, `STRATEGY.md` §6):

> **We do not read your messages.** Not *we cannot*.

Keys are held in KMS, which is exactly what makes this section possible at all — it is why a
vault survives losing every device and every password. E2EE would buy the second sentence and
would turn every ticket in this section into "your messages are gone forever, including the ones
from people who cannot write them again." That trade was made deliberately. Do not soften either
half of it, in a ticket, in the UI or in marketing copy.

### 5.5 The one that is not recoverable, and how to say so

The Android vault is a SQLCipher database whose key lives in the Android Keystore
(`TECH.md` §6.3). That key does not leave the device and cannot be exported. A lost phone means a
lost *local copy*.

That is not a lost vault: everything re-downloads on the next sign-in on a new device, because the
server copy is the durable one. Say it in that order — "your vault is fine, the phone's copy is
just gone" — because the first thing they will hear is the word "lost".

---

## 6. Backups: what runs, and what only exists

### 6.1 What runs

```sh
tools/backup.sh                 # nightly. dump + identity + probe + media mirror + prune
tools/backup.sh --keep 30
tools/restore.sh                # verify the newest backup into a scratch database
```

Verified on the local stack: 17 tables, a 235 KB compressed dump, 428 probe assertions, media
mirrored, and a full verified restore. Two of those assertions are the identity map — deleting
one `auth.users` INSERT from a backup's `identity.sql` and re-checksumming it produces
`RESTORE NOT VERIFIED`, and so does an `auth.identities` shortfall, which nothing else in the
script can see. `roles.sql` is best-effort — `pg_dumpall --roles-only`
needs superuser and Supabase's `postgres` is not one, so it warns and continues. A new Supabase
project provisions the three roles itself, which is why that is survivable.

`identity.sql` holds `auth.users` and `auth.identities` — **email addresses, and password hashes
for any account that has one.** It is the one artefact with personal data in it. Private bucket,
no public access, treated as production data.

### 6.2 What only exists

**The R2 media sync has never been run.** There is no Cloudflare account, no bucket and no
credential for this project. `av_object_sync()` in `tools/backup.sh` is the single function every
object-store call goes through; its `local` implementation copies a directory and is what the
verification above exercised, and its `r2` implementation is written out in full — `rclone sync`
between two remotes, server-side within the account so egress stays zero — and refuses to run
without all five of `AV_R2_ACCOUNT_ID`, `AV_R2_ACCESS_KEY_ID`, `AV_R2_SECRET_ACCESS_KEY`,
`AV_R2_MEDIA_BUCKET`, `AV_R2_BACKUP_BUCKET`. It also refuses if the two bucket names are equal: a
copy inside the bucket it is backing up is not a backup.

When the account exists, this is `AV_OBJECT_STORE=r2` and five secrets. It is not a design task.

One shape difference to know before that day: an `r2` backup holds `media.manifest.tsv` and **no**
`media/` directory — the objects stay in the backup bucket and only the list is local.
`tools/restore.sh` decides how to count media from `manifest.json`'s `object_store` field rather
than from the directory listing, and reads the manifest first in every branch. It used to test for
the directory first, and `av_object_sync_r2` used to create an empty one, so every R2 restore
would have counted zero objects against a manifest saying N and failed verification from the day
production was switched on. A permanently red nightly check is worse than no check: it teaches
whoever is on call to ignore the one alarm that says the backup is bad. Reproduced with a
synthetic r2-shaped backup, and re-checked after the fix — including with a stray empty `media/`
directory present, which no longer changes the answer.

### 6.3 The recovery migration is not applied

`web/src/lib/server/recovery/schema.sql` is the migration this feature needs, written out in full
so it can be lifted verbatim into `supabase/migrations/` under the next free number (0006 is
envelope encryption). Every statement in it
has been applied to a scratch PostgreSQL 17.6 database on top of a restore of 0001–0005, and all
six RPCs were exercised. It is not in `supabase/migrations/` because that directory belongs to
another area — the same convention `create_collection` followed on its way into 0005 (see the
REQUIRED MIGRATION block in `web/src/routes/o/_server/data.ts`).

Until it lands, `/o/account` says so in plain words rather than showing a broken form, and §5.2's
self-service paths are unavailable — every lockout is §5.3.

### 6.4 Housekeeping

**Backup directories are gitignored, and `backup.sh` checks.** `tools/backup.sh` defaults to
`./.backups` and `AV_MEDIA_DIR` to `./.media`; `.gitignore` now covers both. That matters more
than it sounds: `.backups/<stamp>/identity.sql` is email addresses and GoTrue password hashes, so
one `tools/backup.sh` followed by one `git add -A` would commit every user's credentials
permanently. Belt and braces, `backup.sh` refuses to write to any path inside this git work tree
that `git check-ignore` does not cover, and refuses to read a media directory in the same
position — so `--out ./somewhere-else` fails loudly rather than quietly. Outside the work tree
(`/var/backups/av`, a mounted volume) nothing is asserted and nothing needs to be.

**Released person rows.** `app.adopt_person` detaches the empty person and vault that signing in
created for the caller; it deliberately deletes neither, because every vault-scoped foreign key in
this schema is `ON DELETE CASCADE` and a delete there is one forgotten table away from destroying
content. The result names the row as `released_person_id`. They are unreachable — `auth_user_id`
is null, so `app.current_person_id()` never resolves to one — and they hold nothing. Each one is
also recorded in `recovery_event.released_person_id`, which is what makes them identifiable at
all: a recipient who has never signed in ALSO has a null `auth_user_id` and a vault, and that
vault is waiting for them. Never sweep by shape. Sweep by the audit trail:

```sql
select e.released_person_id, v.id as vault_id, e.occurred_at
  from public.recovery_event e
  join public.person p on p.id = e.released_person_id and p.auth_user_id is null
  left join public.vault v on v.owner_person_id = p.id
 order by e.occurred_at desc;
```

Leaving them costs a row each and nothing else, which is the recommendation. If you do sweep one,
delete the vault first and the person second (`vault.owner_person_id` is `ON DELETE RESTRICT`),
and re-run the query above afterwards rather than by hand. Do not make this a cron job: an
automated process that deletes person rows is the exact shape of the bug this design removed.

---

## 7. Reference

### 7.1 Everything an operator can call

All of these are `service_role` / superuser, all idempotent, all safe to re-run.

| Call | Does |
| --- | --- |
| `app.tick(worker, limit)` | one poll: reap, sweep `not_after`, claim and run |
| `app.execute_reveal(collection_id)` | reveal now; no-op if already revealed or cancelled |
| `app.reveal_late_approvals(collection_id)` | reveal items approved after the reveal |
| `app.reap_leases()` | return expired leases to `pending` |
| `app.sweep_not_after()` | hold jobs past their window for a human |
| `app.recompute_reveal_instants()` | re-derive `reveal_at` from the intent against today's tzdata |
| `app.record_heartbeat(name)` | beat, and enqueue the next beat |
| `app.adopt_person(person_id, kind, may_displace)` | the manual account repair of §5.3 |

### 7.2 Job states

`pending` → `claimed` → `done`, or `failed` (retries until `max_attempts`), or `needs_attention`
(§2 — a human), or `cancelled` (retired by hand). The live-dedupe index covers `pending`,
`claimed` and `needs_attention` only, which is how next year's birthday reuses this year's key.

### 7.3 Things that look broken and are not

- **An archived or hidden item still flows through `sync_pull`.** Deliberate. `TECH.md` §5.2: the
  sync stream must never filter on a mutable predicate, or a device that never saw the change
  never learns about it. Filtering happens in the client's read queries.
- **`updated_at` is not `now()`.** It is allocated by `app.stamp()` under the vault row lock, so
  it is commit-ordered per vault. `TECH.md` §5.1. Never "fix" it to `now()`; that reintroduces a
  cursor that silently skips a committed message forever.
- **A tombstone carries no content.** Only `(id, vault_id, deleted_at, updated_at, reason)`.
- **A downloaded export can contain ciphertext, and the page says so.** Once 0006 has resealed a
  vault, `item.body` is null and `item.body_sealed` holds the message; `export_vault` carries both
  columns, so the file has ciphertext in it. 0006's `public.open_for_export()` exists for this
  path — it returns the wrapped DEK and writes an `app.key_access_audit` row — but it is
  `service_role`-only and the web app holds the anon key and must never hold anything stronger
  (`web/src/lib/server/crypto/README.md`). So the export route decrypts nothing, writes no
  key-access audit row (there is no key access to audit), counts the sealed bodies and states it
  both inside the file and on `/o/account`. The seam to close is named in the header of
  `web/src/routes/o/(signed-in)/account/export/+server.ts`: a surface that legitimately holds the
  service-role credential calls `open_for_export()` and opens the bodies with
  `$lib/server/crypto/vault-keys.ts`, which is already written. What must not happen in the
  meantime is the page promising a file that opens with no account.
- **`app.heartbeat` and `app.scheduled_jobs` have RLS off.** They live outside `public`, so
  PostgREST never sees them and only `service_role` has any grant. A `public` table with RLS off
  would be a real problem; `tools/restore.sh` checks for exactly that.
