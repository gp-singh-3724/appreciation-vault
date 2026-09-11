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
| "Those messages are not mine", or a collection landed in the wrong vault | §5.6 — read the manifest before anything else |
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
 where j.job_type = 'reveal'          -- ALWAYS filter on job_type: a database that
   and j.state = 'needs_attention'    -- predates 0012 still holds cancelled
 order by j.not_after;                -- notify.* rows under the same dedupe_key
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

-- Close the held job. Filter on job_type: pre-0012 rows share this dedupe_key.
update app.scheduled_jobs
   set state = 'done', last_error = 'released_by_operator', last_error_at = clock_timestamp()
 where job_type = 'reveal'
   and dedupe_key = 'collection:<collection_id>'
   and state = 'needs_attention';
```

**You are not finished, and nothing has been sent.** `app.execute_reveal` flips the collection to
`revealed`, stamps `revealed_at` on every approved item, and notifies nobody — it enqueues nothing
at all (0012 §1). There is no recipient channel in Stage 1: `public.person` holds no phone and no
email, and the hand-off is deliberately human. The words are now readable by anyone holding the
recipient's link, and **the organizer is the only person who can put that link in front of them.**

So the last step is a message to the organizer — the person who raised this with you — saying it
has revealed and they can hand it over now. Do not contact the recipient: you would be telling
them about a surprise that is not yours to give (`STRATEGY.md` §3 decision 8), and you do not have
an address for them anyway. Nothing is on a timer after this point; a hand-off an hour later is
still the right day, which is the whole reason §2.2's question is about the day and not the hour.

If `execute_reveal` reported `outstanding` above zero, say that too: those messages are still
pending the organizer's read, they are not lost, and each one reaches the recipient the moment it
is approved (`t_item_reveal_late_approval`). `collection.moderation_outstanding_at` is the record,
and it is the only record — there is no queue row to chase.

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
  operation refuses, and it is right to.** `adopt_person` moves a *binding*; it has no way to
  merge two vaults, and doing it by hand is what §5.6 exists to stop you doing.
  **Do not tell them to make a second account.** Two live vaults for one human is the failure this
  product spent 0010 and `FEATURES.md` §3.2 avoiding, and a year later neither of them is
  findable. Two right answers instead:
  - if what they are holding is a *collection* that should land in the vault they already have —
    the ordinary case, and the whole of Door B — that is the consented join, not a recovery. Send
    them back to the claim page signed in as themselves and let them answer the question it asks.
    §5.6.
  - if it is genuinely their *old vault* they are trying to reach and they happen to have signed
    in with an account that has content in it, have them repeat from an account that does not.
    That is a browser-session problem, not an instruction to live in two accounts.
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

### 5.6 A collection was joined into the wrong vault

**Symptom:** "those messages aren't mine." "My cousin clicked the link and now it's on her
account." An organizer says the collection page reads *claimed by* an address that is not the
recipient's. Or the recipient claims and finds fourteen messages they have never seen.

**Read §5.3's last two paragraphs before you touch anything.** The one time this product destroyed
content, it was an emptiness check written by hand — a list of tables that was one table short —
and what it destroyed was a lone photo in an account somebody had signed into once. That check is
now generated from `pg_constraint` precisely because a person in a hurry cannot be trusted to
remember fourteen foreign keys. **A cross-vault move is that same operation with the safety catch
off**: it touches content, in two vaults, one of which belongs to a third party who did nothing
wrong. Nothing here is 2am work. A joined collection is not lost — it is in the wrong vault, and
it is still there in the morning, when you are awake.

#### What a join is

`FEATURES.md` §3.2, Door B. A person claims a collection with an account that **already holds a
vault here**. Before the two doors that raised `AV004 account_not_empty` and dead-ended. Now the
claim page asks them a question — *"These 14 messages were collected for you. Add them to your
vault?"*, the count and the occasion, never a word of the messages — and only on an explicit yes
does the collection move into the vault they already own.

Two database calls, and the difference between them is the whole design:
`public.claim_join_preview(p_reveal_token)` **moves nothing, spends nothing and writes nothing** —
it exists to render one sentence and one button, and calling it and walking away leaves the link
exactly as usable as it was. `public.claim_join(p_reveal_token, p_resealed)` is the second,
deliberate act: it re-parents the items onto the caller's vault, writes the manifest and spends
the link, in one transaction. The caller's own vault **keeps its id** — it is the
collection-minted vault that is emptied and left behind — which is why the person's existing
device resyncs instead of re-downloading a stranger's vault.

Three things follow that matter to you at 2am:

- **It is never automatic.** If somebody is sitting in a vault they should not be in, a human
  answered yes. That is by design: everyone who already holds a vault here is an organizer or a
  self-seeder, which is to say exactly the people standing in the WhatsApp group the link was
  pasted into. An automatic join would have served the leaker and spent the link silently.
- **It is logged as a manifest** in `public.recovery_event`, and the manifest is what makes it
  reversible.
- **The link is still spent.** "Claimed once" means *ever adopted*, per the audit trail, not
  "currently bound" (0010's header; `tests/06` TEST 25). Undoing a join does **not** hand the link
  back its claim authority, and it must not — that rule is what stops a leaked link stealing a
  vault after the fact. A recipient who needs in after an undo comes in through a fresh link the
  organizer mints, or through §5.3.

#### Rule 0: you cannot do this in `psql`

`pgcrypto` ships no AEAD, so **Postgres cannot open or seal an item body at all** (`0006`'s
header says so at the top and it is the reason the crypto lives in TypeScript). The body envelope's
AAD binds **(vault_id, item_id, key_version)**, so:

> `update public.item set vault_id = …` **does not move an item.** It produces rows that will
> never decrypt again, in someone's private vault, and nothing fails until the day that person
> taps the card.

There is exactly one reversal and it is a program: it opens each body under the vault it is in and
re-seals it under the vault it is going to, with a fresh `body_key_version`, and it verifies what
it wrote before it commits. **If you find yourself about to type an `UPDATE` against
`item.vault_id`, `item.body_sealed`, `item.body_key_version`, `media_object.vault_id` or
`item_media.vault_id`, stop.** That is the §5.3 photo, at scale.

**Today, nothing is sealed — and that is a trap, not a reprieve.** `create_collection` provisions
no vault key and `submit_contribution` writes plaintext `body` jsonb, so on this deployment every
`body_sealed` is null, `claim_join`'s `sealed_count` is 0, and a re-parent really would be enough.
The day the reseal pass of `TECH.md` §6 runs, that stops being true for every row it touches, and
nothing in the schema will remind you. So: **check `sealed` in the 5.6.1 query before you believe
any of this is simple**, and never write a procedure that assumes zero. `web/src/lib/server/
recovery/reseal.ts` is the module that does it properly and its header is worth the four minutes.

#### 5.6.1 Look — read the manifest, change nothing

The manifest is a `recovery_event` row. Ids and counts, no name and no content, like every other
row in that table.

```sql
-- Everything that has ever happened to this person's bindings, joins included.
select id, kind, occurred_at, actor_auth_user_id, prior_auth_user_id,
       released_person_id, link_id, manifest
  from public.recovery_event
 where person_id = '<person_id>'
 order by occurred_at desc;
```

```sql
-- Just the joins, newest first, across the whole database. Use this when all
-- you have been given is "it went to the wrong place".
select id, person_id, occurred_at, actor_auth_user_id, manifest
  from public.recovery_event
 where kind in ('collection_joined', 'collection_join_undone')
 order by occurred_at desc
 limit 50;
```

A manifest names, at minimum: the **collection**, the **from-vault**, the **to-vault**, the
**key_version** the items were sealed under on arrival, and the **item count** at the moment of
the move. `\d public.recovery_event` settles whether the implementation put those in a `manifest`
jsonb or in discrete columns; the field names are the same either way, so adjust the projection
and not the reasoning.

Then confirm the rows are where the manifest says they are. `item.collection_id` is what
identifies every row the join touched, and it survives the move — that is the entire reason the
undo is possible:

```sql
select i.vault_id, count(*) as items, min(i.created_at), max(i.created_at),
       count(*) filter (where i.body_sealed is not null) as sealed,
       array_agg(distinct i.body_key_version) as key_versions
  from public.item i
 where i.collection_id = '<collection_id>'
 group by i.vault_id;
```

One row means everything is in one place. Two rows means a previous move was partial — **stop and
do not run another one**; reconcile by hand-checking which ids are where before anything else.

And what else travelled with them:

```sql
-- Media and the join rows that carry it.
select m.vault_id, count(*) from public.media_object m
  join public.item_media im on im.media_id = m.id
  join public.item i        on i.id = im.item_id
 where i.collection_id = '<collection_id>' group by 1;

-- The contributors' relationship rows, per vault.
select r.vault_id, count(*) from public.relationship r
 where r.person_id in (select distinct i.author_person_id from public.item i
                        where i.collection_id = '<collection_id>')
 group by 1;

-- Where the collection itself now points.
select id, state, recipient_person_id, recipient_vault_id, organizer_person_id
  from public.collection where id = '<collection_id>';
```

#### 5.6.2 Decide — three questions, in this order

1. **Which case is this?** A *wrong claim* — somebody who is not the recipient answered yes — is
   an undo. A *changed mind* — the right person joined and would rather the collection sat
   separately — is also an undo, and is the easier conversation. "I want the messages but not on
   this account" is neither: that is §5.3, a binding move, and nothing needs to cross vaults.
2. **Has the destination vault changed since the join?** The undo moves back exactly what the
   manifest names. It cannot unsay a block, it cannot recover an item somebody deleted in the
   meantime, and it cannot reach an export somebody has already downloaded. Check before you
   promise anything:
   ```sql
   select count(*) filter (where reason = 'blocked_contributor')  as blocked,
          count(*) filter (where reason = 'owner_deleted')        as deleted,
          max(deleted_at)
     from public.tombstone
    where vault_id = '<to_vault_id>' and deleted_at > '<join occurred_at>';
   ```
   A non-zero `blocked` here is the §4.6 safety control having fired inside the wrong vault, and
   those items are **gone** — deleted rows, contentless tombstones. Say so plainly rather than
   discovering it after the undo.
3. **Is the person on the other side of this in the loop?** The from-vault side is usually a
   recipient who has not signed in and knows nothing. The to-vault side is a real human whose
   private vault is about to have fourteen rows taken out of it. Tell them first; do not undo and
   then explain.

#### 5.6.3 Undo it

The reversal is the operator call listed in §7.1. It takes the **manifest row's id** — not a
collection id, not a pair of vault ids — so that the thing it reverses is the thing that was
actually recorded, and so that running it twice is a no-op rather than a second move.

```sh
# Confirm what is actually deployed here before you build a command around it.
# Nothing back means the join is not deployed in this database and you are
# pointed at the wrong environment.
psql "$AV_DB_URL" -c "\df+ public.*join*"
```

**Which of two shapes you are in is decided by `sealed` from 5.6.1.**

- `sealed = 0` — every body is plaintext `jsonb`, which is every deployment until the reseal pass
  of `TECH.md` §6 runs. The reversal is a re-parent inside one transaction and lives entirely in
  the database.
- `sealed > 0` — the reversal must open and re-seal, so it runs through the same
  application-side path the join used (`web/src/lib/server/recovery/reseal.ts`, with the vault
  ids swapped). **A database-only undo is wrong here and will not say so.** If the deployed
  function is the SQL-only one and `sealed > 0`, do not run it: that is the moment to stop, and
  the fix is code, not a faster hand.

Run it against the manifest id from 5.6.1. What it must do, and what you should see it report:

- every item with that `collection_id` opened under the to-vault context and **re-sealed** under
  the from-vault's active DEK, with `vault_id`, `body_sealed` and `body_key_version` written
  together;
- `item_media`, `media_object` and each author's `relationship` row moved back with them;
- `collection.recipient_person_id` / `recipient_vault_id` pointed back;
- stamps allocated by `app.stamp()` in **both** vaults, and tombstones written in the to-vault, so
  the device that is currently holding those rows learns they are gone rather than keeping a copy
  for ever (`TECH.md` §5.1, §5.2);
- a `collection_join_undone` row in `recovery_event` carrying the manifest id it reversed.

It is idempotent in the sense every other write in this document is: re-running it after a
completed undo finds nothing to move and says so. It is **not** safe to run two of them
concurrently — do one, check it, then the next.

#### 5.6.4 Check afterwards

```sql
-- 1. Everything is in one vault again, and it is the right one.
select vault_id, count(*) from public.item
 where collection_id = '<collection_id>' group by 1;

-- 2. The integrity check that actually matters, and it reads no content:
--    no item may be sealed under a key version that does not exist for the
--    vault it is now in. A row here is a body that will never open again.
select i.id, i.vault_id, i.body_key_version
  from public.item i
  left join app.vault_key k
         on k.vault_id = i.vault_id and k.version = i.body_key_version
 where i.body_sealed is not null and k.vault_id is null;

-- 3. The undo is in the audit trail.
select id, kind, occurred_at, manifest from public.recovery_event
 where kind = 'collection_join_undone' order by occurred_at desc limit 5;

-- 4. The claim is still spent — the link cannot be used again.
select l.id, l.kind, l.claimed_at, l.revoked_at
  from public.recipient_link l where l.collection_id = '<collection_id>';
```

Query 2 must return **zero rows**. It is the one check that catches a hand-written move, a
half-finished one, or a DEK rotation that landed mid-undo, and it costs nothing to run. Run it
again the next morning.

Know what it is worth, though: while every `body_sealed` is null it is *vacuously* empty and has
proved nothing. Compare the `sealed` count from 5.6.1 before and after — if both are zero, query 1
is your evidence and query 2 is a habit you are keeping for the day it starts biting.

Then the client side. The to-vault's owner has a device holding rows that no longer exist; the
tombstones are what remove them on the next sync. If a device is visibly stale after that —
messages still showing that are not in the database — bump the vault's sync epoch and let it
full-resync rather than reasoning about a cursor:

```sql
update public.vault set sync_epoch = sync_epoch + 1 where id = '<to_vault_id>';
```

#### 5.6.5 What to tell people

**The person whose vault it passed through.** They are the one owed the fullest explanation, and
they did nothing wrong — a screen asked them a question and they answered it. Say what moved, that
it has moved back, that nothing of *theirs* was touched, and that you did not read anything. Do not
tell them how many messages it was or who wrote them; it is not their information any more.

**The recipient.** Lead with the words being safe, then the mechanics: *"They are all there, and
they are yours. Nobody deleted anything."* Then the link: the one they were sent cannot be used
again, so the organizer mints them a fresh one — that is one message to the organizer, not a
support project. If items were blocked away inside the wrong vault, say the number and say it is
not recoverable; do not let them find that out later.

**The organizer.** They are the only person who knows who the recipient actually is, which is the
whole reason the collection page shows *claimed by \<email\>*. Ask them to check it after the new
link is claimed.

**What you must not say** — the same rules as §5.4, plus one. Never *"we merged the accounts"*:
nothing was merged, one collection moved and one vault released. And never imply the join happened
by itself. It did not; somebody said yes, and the honest sentence is that the product asked a
question at a moment when the wrong person was holding the link.

---

## 5A. A collection joined the wrong vault

`claim_join` moves a collection's messages into a vault the claimant already had. It is the one
operation in this product that moves someone's words between vaults, so it is the one that has a
way back.

**When you need this.** Someone claimed a gift into the wrong account — usually because the
reveal link reached them on a phone signed in as somebody else in the family. They will describe
it as "the messages went into my husband's vault".

**What the join recorded.** One row in `recovery_event`, kind `collection_joined`, carrying
`collection_id`, `from_vault_id`, `to_vault_id` and a `manifest` of every item id it moved with
the `key_version` each was sealed under. That row is the whole truth about the move; without it
there is no undo, which is why `claim_join` writes it in the same transaction as the move.

```sql
select id, at, collection_id, from_vault_id, to_vault_id,
       jsonb_array_length(manifest -> 'items') as items
  from recovery_event
 where kind = 'collection_joined'
 order by at desc limit 20;
```

**Putting it back.**

```sql
select public.undo_collection_join(p_event_id := '<the event id>');
```

Service-role only. It restores exactly the rows the manifest names to `from_vault_id` and nothing
else, writes a `collection_join_undone` event, and is a no-op if replayed. If any item was sealed,
pass `p_resealed` the same way `claim_join` takes it — ciphertext under the DESTINATION of the
undo (i.e. the original vault) at its ACTIVE key version. A partial set aborts the whole undo.
There is no half-way state, by construction.

**What to check afterwards.** The item count in the original vault is back to what it was; the
claimant's own items are untouched (the manifest names only what moved); and the reveal link is
still spent — undoing the move does not un-claim the person, because `claim_vault`'s one-shot
rule is keyed on the audit trail and not on where the rows currently live. If the right person
now needs to claim, that is §5.3, not this.

**What to tell them.** That the messages are back where they were, that nothing was lost, and
that the person who wrote each one is unchanged. Do not describe it as a deletion; nothing was
deleted.

**Read §5.3 before you do any of this.** That section exists because a lone photo was once
cascaded away by a hand-written emptiness list. The manifest is what makes this operation
different — it is a list the database wrote, not one a person reconstructed at 2am.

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

**A consented join (§5.6) releases one too** — the person row and now-empty vault that
`create_collection` minted for the recipient, once the collection has moved into the vault that
person already owned. Same rule, and one extra reason not to sweep in a hurry: if a join is ever
undone, that pair is where the collection goes back to. Leave released rows alone for at least as
long as a support conversation could still be open.

Leaving them costs a row each and nothing else, which is the recommendation. If you do sweep one,
delete the vault first and the person second (`vault.owner_person_id` is `ON DELETE RESTRICT`),
and re-run the query above afterwards rather than by hand. Do not make this a cron job: an
automated process that deletes person rows is the exact shape of the bug this design removed.

**Surfacing telemetry, and what it means that you can read it.** `public.surfacing_event` is the
one table in this schema whose rows exist only to be analysed: `vault_id`, `item_id`, `channel`,
`outcome`, `occurred_at`. No content, ever — but these four facts about a private moment *do* reach
a server you can read, which is why the Play Data safety form has to declare app interactions and
why the table must never grow a column saying *why* something surfaced (`STRATEGY.md` §3 decision 9
refuses that inference with a sensor; it must not be made by schema either). There is **no
retention job** in Stage 1 and that is a decision, not an omission: the pilot is 12–50 people, the
corpus is small enough to reason about by hand, and an automated delete here would be another cron
job touching vault-scoped rows. Watch the size instead, and revisit when the widget ships:

```sql
select channel, outcome, count(*), min(occurred_at), max(occurred_at)
  from public.surfacing_event group by 1, 2 order by 3 desc;
```

If it ever needs pruning, prune by age only, leave the most recent row per vault alone, and write
it down here first. The device-side ledger that feeds these pushes has its own retention rule on
the client; this paragraph is about the server copy only.

---

## 7. Reference

### 7.1 Everything an operator can call

All of these are `service_role` / superuser, all idempotent, all safe to re-run.

| Call | Does |
| --- | --- |
| `app.tick(worker, limit)` | one poll: reap, sweep `not_after`, claim and run |
| `app.execute_reveal(collection_id)` | reveal now; no-op if already revealed or cancelled. Enqueues nothing and notifies nobody — §2.3 |
| `app.reveal_late_approvals(collection_id)` | reveal items approved after the reveal |
| `app.reap_leases()` | return expired leases to `pending` |
| `app.sweep_not_after()` | hold jobs past their window for a human |
| `app.recompute_reveal_instants()` | re-derive `reveal_at` from the intent against today's tzdata |
| `app.record_heartbeat(name)` | beat, and enqueue the next beat |
| `app.adopt_person(person_id, kind, may_displace)` | the manual account repair of §5.3 |
| `…undo_collection_join(recovery_event_id)` | reverse a consented join — §5.6. **Not idempotent under concurrency**: one at a time, and check §5.6.4 in between. Confirm the exact name with `\df+ *undo_collection_join*`; it re-seals bodies, so it is a program and not a statement you can write yourself (§5.6 rule 0) |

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
- **`item.body_key_version` lower than its vault's `active` key version.** Normal: a DEK rotation
  re-seals in batches and every item is on the old version until its own batch runs (`0006`). What
  is *not* normal is a version that does not exist for that vault at all — that is §5.6.4 query 2,
  and it means a body will never open again.
- **Two items in one vault with different `collection_id`s.** Also normal, as of 2026-09-11: a
  person has one vault and collections land in it (`FEATURES.md` §3.2). A vault holding two
  collections is the product working, not a merge that went wrong.
- **`due_now` on `scheduler_health` is 0 in steady state, and that is the point.** Until 0012 every
  reveal left two rows in the queue that nothing could run, so `due_now` and `overdue` only ever
  rose and the one dashboard `TECH.md` §7.1 says to watch above all others was always non-zero. It
  is now honest: a number above zero means jobs really are waiting, and `overdue` above zero for
  more than a few minutes means nothing is polling (§3). `app.enqueue_job` refuses a job type no
  handler claims (22023), so the queue cannot silently re-acquire permanent residents — which also
  means adding a job type is two edits: `app.internal_job_types()` or `app.worker_job_types()`, and
  a handler in `app.run_job` or the worker.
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
