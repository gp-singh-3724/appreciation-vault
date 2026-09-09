# `worker/` — the scheduled-jobs worker

The cron worker from `TECH.md` §5: a `scheduled_jobs` table polled every minute,
plus the three jobs that must not depend on that table to run. It drives reveals,
nudges, deadline closes, the nightly timezone recompute, the heartbeat, and the
Supabase keepalive.

Self-contained: its own `package.json`, its own lockfile, its own `tsconfig`.
Nothing in `web/` or `shared/` imports from here, and nothing here imports from
them. The only shared artefact is `src/db/database.types.ts`, which is generated
into both this module and `web/` by `tools/gen-types.sh`.

```
src/
  index.ts              export default { scheduled, fetch }
  env.ts                bindings -> parsed Config
  clock.ts              Clock, and the fake one the reveal tests run on
  log.ts                structured logging; the TECH.md §6 scrub lives here
  db/
    contract.ts         the worker <-> schema RPC contract, and why it is RPCs
    port.ts             JobsPort — what handlers depend on
    supabase-port.ts    the only file that imports supabase-js
    database.types.ts   GENERATED (currently a placeholder — see below)
  jobs/
    types.ts registry.ts runner.ts payload.ts
    reveal.ts nudge.ts deadline_close.ts
    tz_recompute.ts heartbeat.ts keepalive.ts
test/                   vitest; no network, no Docker, no Supabase
```

---

## `wrangler dev` does not fire cron triggers

This is the single most important thing to know before debugging anything here.

`wrangler dev` starts an HTTP server. It does **not** run your `triggers.crons`
on a schedule — not once, not ever. If you start it and wait, nothing happens,
and nothing is wrong.

To fire a scheduled event locally you must ask for one, and you must start the
dev server with the flag that exposes the route:

```bash
cd worker
npm run dev              # = wrangler dev --test-scheduled

# then, in another shell — note the cron string is URL-encoded, spaces as '+'
curl 'http://localhost:8787/__scheduled?cron=*+*+*+*+*'      # drain the queue
curl 'http://localhost:8787/__scheduled?cron=*%2F5+*+*+*+*'  # heartbeat
curl 'http://localhost:8787/__scheduled?cron=8+3+*+*+*'      # nightly
```

`make worker` runs bare `npx wrangler dev`, which omits `--test-scheduled`, so
`/__scheduled` returns 404 there. Use `npm run dev` from `worker/` instead.

In deployed environments `/__scheduled` does not exist at all. Use the authorised
`POST /admin/run` endpoint below.

### So test the reveal with a fake clock, not with the dev server

`TECH.md` §7.1 calls the reveal scheduler "the highest-consequence component" in
the product — "a missed or mistimed reveal is a ruined birthday and an
unrecoverable first impression" — and says it "deserves more test coverage than
any other part of the system."

You cannot get that coverage by poking a dev server. The cases that matter are
about *time*:

- fires at 23:50 in the recipient's local timezone — late, but still the birthday;
- refuses to fire at 00:10 the next local day, and pages a human instead;
- a replay after an incident reveals once, not twice;
- an organizer who moderated 9 of 12 messages does not block the birthday.

Manufacturing those against a real clock means waiting, or lying to your machine.
So the handlers take a `Clock` and a `JobsPort`, both injected, and the tests
supply fakes:

```bash
cd worker && npm test
```

`test/reveal.test.ts` is the file that matters. Every case in it maps to a
numbered rule in `TECH.md` §7.1 and says so in a comment. When you change reveal
behaviour, change that file first.

---

## What runs when

| Cron | What it does | Why it is its own trigger |
| --- | --- | --- |
| `* * * * *` | claims and runs `reveal`, `nudge`, `deadline_close` | TECH.md §5 — poll every minute |
| `*/5 * * * *` | `heartbeat` | see below |
| `8 3 * * *` | `tz_recompute`, then `keepalive` | TECH.md §7.1 rule 2, §7.0 gotcha 1 |

**The heartbeat is deliberately not queue-driven.** `TECH.md` §7.1: "A dead
worker produces a perfectly clean error rate." A heartbeat claimed through
`app.claim_jobs` cannot detect a broken `app.claim_jobs` — it would simply stop
beating, with no error anywhere, which is the exact failure it exists to catch.
On its own trigger, a wedged queue still leaves a beat and `/health` still
reports the backlog.

**The alert lives outside this worker.** Nothing in here can page anyone while it
is not running. Point an external uptime probe at `/health` and alert on the
non-200. That probe is the monitoring; this code is only the evidence.

`tz_recompute` and `keepalive` are off the queue for the same reason in weaker
form: if the queue is wedged, reveal instants must still be re-derived nightly,
because a stale instant compounds silently every night that passes.

All six handlers stay in `registry.ts`, so any of them can also be enqueued as a
row and replayed by hand.

---

## HTTP surface

| Route | Auth | Meaning |
| --- | --- | --- |
| `GET /health` | none | Liveness. 503 when the last heartbeat is older than `HEARTBEAT_STALE_SECONDS`. |
| `GET /health/reveal` | none | 503 when any job has landed in `needs_attention`. |
| `POST /admin/run` | `Bearer $ADMIN_TOKEN` | Runs one cron path by hand. Body: `{"cron":"* * * * *"}`. |
| anything else | — | 404 |

Two probes, on purpose. `TECH.md` §7.1: "Monitor it specifically, alert on it
separately from everything else." A backed-up queue and a dead worker are
different pages with different responses, and merging them means the reveal alert
gets muted along with everything else during an unrelated incident.

Unauthenticated responses carry a status word and nothing else. With the admin
bearer they also carry queue counts.

`POST /admin/run` is safe to hit repeatedly: every transition is guarded in SQL,
so a replay either does the work or does nothing (`TECH.md` §7.1 rule 1).

---

## The contract with the database

**The worker writes no SQL.** Every state change is a Postgres function in the
`app` schema, called over PostgREST. A `WHERE`-guarded transition is only
trustworthy inside the transaction that performs it, so the guard has to live in
the function — the worker decides *what* to call and *when*, and nothing else.

`src/db/contract.ts` lists the ten functions it calls and what each returns.
`app.claim_jobs` is named by the build plan; the other nine are this module's
proposal for the same boundary. If the schema lands different names or argument
shapes, the change is confined to `supabase-port.ts` and the corresponding type.

Two things the schema side has to provide for any of this to resolve:

1. `app` in `[api].schemas` in `supabase/config.toml`, or PostgREST answers
   `PGRST106` and no RPC is reachable.
2. `execute` on those functions granted to `service_role`.

### Transport

`@supabase/supabase-js` over plain HTTPS. **Not `pg`, not `postgres.js`** —
Workers cannot open a TCP socket to Postgres without Hyperdrive, and a driver
would be the wrong shape here anyway.

### Secrets

The service-role key bypasses RLS. It arrives as a wrangler secret and exists
nowhere else — never in the web app, never in the Android app, never in the repo.

```bash
npx wrangler secret put SUPABASE_SERVICE_ROLE_KEY --env production
npx wrangler secret put ADMIN_TOKEN --env production   # openssl rand -hex 32
```

Locally, copy `.dev.vars.example` to `.dev.vars` (git-ignored) and fill it from
`supabase status -o env`.

---

## Logging

`TECH.md` §6: *"No message content in logs. Ever. Scrub at the logger, from the
first commit. Impossible to retrofit, because by then the leaks are already
written to disk."*

Three mechanisms, in `src/log.ts`:

1. `LogFields` is `Record<string, string | number | boolean | null>`. A payload,
   a row, or a response body is a compile error, not a judgement call.
2. `sanitise()` re-checks at runtime and replaces any non-scalar with
   `[redacted:non-scalar]`. It never stringifies an unknown object.
3. **PostgREST error messages are never logged** — only `error_code`. PostgREST
   puts row values in `details` and `hint`, and a check-constraint violation can
   quote an item body verbatim. Messages survive only for errors this codebase
   raises itself, whose text is a literal we wrote.

`test/log.test.ts` enforces all three. If one of those tests starts failing, the
fix is never to change the assertion.

Job logs carry `job_id`, `job_type`, `attempts`, `outcome`, `duration_ms` and
scalar counts. The queue roll-up is emitted only when something happened: 1,440
"nothing to do" lines a day would bury the ones that matter.

---

## Commands

```bash
npm install          # or: make setup  (npm ci, from the committed lockfile)
npm test             # vitest — no network, no Docker, no Supabase
npm run typecheck    # tsc --noEmit; also part of `make check`
npm run dev          # wrangler dev --test-scheduled
npm run deploy       # wrangler deploy --env production
npm run tail         # live logs from the deployed worker
```

`package.json` has an `allowScripts` allowlist (npm 11 blocks install scripts by
default). `esbuild` and `workerd` need theirs to run or `wrangler` cannot start.

---

## Current state

Scaffold. The handlers are complete and tested against fakes; nothing has run
against a real database yet, because the RPCs on the other side of
`contract.ts` do not exist yet.

`src/db/database.types.ts` is a **hand-written placeholder** describing exactly
those RPCs. Once the migrations land, `make types` overwrites it with the real
generated file, and any drift in an RPC name or argument list becomes a compile
error in `supabase-port.ts` — which is the point of committing it.

Before the first deploy:

- set `SUPABASE_URL` for `env.production` in `wrangler.jsonc` (currently
  `REPLACE_ME`);
- put both secrets;
- point an uptime probe at `/health` and a separate one at `/health/reveal`.
