# Appreciation Vault — Continuous Integration

**Audience:** whoever is about to push, and whoever is staring at a red check.
**Companions:** `TECH.md` §10 (build order), §6 (security), §7.3 (the package name);
`DESIGN.md` §12 (tokens); the root `Makefile`, which is the local half of everything here.
**Owns:** `.github/workflows/ci.yml`, `.github/workflows/instrumentation.yml`, this file.

Everything in this repository is currently green **on one machine, once**. That is not a
property, it is an anecdote. These two workflows turn it into a property.

> **Status: written, not yet executed.** There is deliberately no git remote — publishing this
> code is the owner's decision, not an agent's — so no run of either workflow exists. §5 draws
> the line between what was actually verified and what is merely expected to work. Read it
> before you trust a green check that has never existed.

---

## 0. Three rules

1. **Every action is pinned to a commit SHA**, with the human-readable tag in a trailing
   comment. A tag is mutable and can be repointed at new code by whoever owns it; a SHA cannot.
   Bump the SHA and the comment together, in the same commit, or the comment becomes a lie.
2. **Never weaken a check to make a run green.** Every gate in `ci.yml` corresponds to a class
   of bug that has already happened here or is specifically called for in `TECH.md`. The
   type-drift check exists because drift between the two copies of `database.types.ts` caused a
   real bug. The SQL suite exists because `TECH.md` §7.1 says the reveal deserves more coverage
   than anything else in the system.
3. **CI is a floor, not a ceiling.** §4 lists, in detail, the things it structurally cannot
   check. None of them are small.

---

## 1. `ci.yml` — on every push and every pull request

Five independent jobs run in parallel, plus one aggregator. No job depends on another, so a
Kotlin failure does not hide a SQL failure.

| Job | What it proves | Roughly |
| --- | --- | --- |
| `gradle` | The shared KMP module builds and its tests pass; the design-token gates hold; the Android unit tests pass; the debug APK assembles; the on-device test sources still compile. | 8–15 min |
| `web` | The contributor flow type-checks end to end, including the compiled inlang messages. | 2–4 min |
| `worker` | The scheduled-jobs worker type-checks and its unit suite passes. | 1–3 min |
| `database` | A real Supabase stack starts, every migration applies in order, the seed loads, and the SQL suite passes. | 5–10 min |
| `generated` | Every committed generated artefact is exactly what today's sources produce. | 8–12 min |
| `ci` | All five above succeeded. This is the one status to protect a branch on. | seconds |

### 1.1 `gradle`

Runs, in one invocation:

```
./gradlew checkTokens :shared:build :shared:allTests \
          :androidApp:testDebugUnitTest :androidApp:assembleDebug
```

then `:androidApp:compileDebugAndroidTestKotlin` separately.

JDK 21 (temurin) — **not** 25 or 26. AGP 9.3.1 does not support a newer JDK, which is the same
reason the `Makefile` exports `JAVA_HOME` rather than trusting `PATH` (every Homebrew JDK is
keg-only, so `java` does not resolve on the development machine at all).

That last step is the one worth explaining. The on-device tests are *executed* by
`instrumentation.yml`, not here — but they are *compiled* here, on every change. Without that,
a refactor breaks them silently and nobody finds out until a nightly run twelve hours later,
by which point the change is buried under four more.

> **`checkTokens` in this job is weaker than it looks.** `:shared`'s compile tasks depend on
> `generateTokens`, and `generateTokens` is ordered before `checkTokens`, so by the time
> `checkTokens` compares the committed files against what the generator produces, the generator
> has already rewritten them. The *staleness* half of the gate is therefore tautological in this
> invocation. (Confirmed from the task graph: `./gradlew checkTokens :shared:build --dry-run`
> lists `:shared:generateTokens` before `:shared:checkTokens`. The same is true of
> `make check` locally, for the same reason.)
>
> Its other three gates — light/dark key parity, forbidden colour maths in the generator, WCAG
> AA below 4.5:1 — are fully enforced here. Real staleness is caught by the `generated` job,
> which runs `checkTokens` **alone**, with `generateTokens` nowhere in the task graph. Both
> invocations are load-bearing. Do not delete either as a duplicate.

The Gradle wrapper is checksum-validated before anything runs it. `gradlew` is an executable
jar committed to the repository; validating it is the only thing between a poisoned wrapper and
arbitrary code execution on the runner.

### 1.2 `web` and `worker`

Node **24**, from `web/.node-version` and the root `.node-version` respectively — read via
`node-version-file` so the pin lives in one place and CI cannot drift from a local `nvm`/`fnm`.
The development machine currently has node 26 on `PATH`; `web/package.json` declares
`"node": ">=24.0.0 <27.0.0"` and CI deliberately runs the floor, not whatever is newest.

`npm ci`, never `npm install`: it installs the lockfile exactly and fails when `package.json`
and the lockfile disagree, instead of quietly resolving something new.

`web`'s `npm run check` compiles the inlang messages before type-checking, so a missing Hindi
string is a CI failure rather than a blank space on a real page. `worker` runs `tsc --noEmit`
and then `vitest run` — the worker suite uses in-memory fakes (`worker/test/fakes.ts`), so it
needs no Docker, no Supabase and no network. It includes the log-scrubbing tests that enforce
`TECH.md` §6's *"no message content in logs. Ever."*

### 1.3 `database`

Starts a real local Supabase stack, which is a materially stronger check than the throwaway
`supabase/tests/run.sh` path used on the development machine, where Docker is not running.
`run.sh` has to load `supabase/tests/_shim.sql` to fake `schema auth`; it explicitly cannot
cover GoTrue's real `auth.users`, real JWT verification, PostgREST's view of the GRANTs, or
storage. CI has the actual stack, so it covers the first three for free.

Consequences that matter:

- **Files starting with `_` are skipped.** `_shim.sql` is a helper for a bare cluster and
  **fails** against the real stack, which owns `schema auth`. Never widen the glob to `*.sql`.
- **No `supabase db reset`.** On a fresh runner, `supabase start` already applies every
  migration and loads `seed.sql`. Locally you *do* need the reset (`make db-test` does one),
  because a long-lived stack still carries the mutations the previous test run made.
- **The harness captures psql's output to a file** instead of piping it into `sed`. In a
  pipeline the shell reports `sed`'s exit status, so a failing assertion would exit 0 and the
  whole harness would be decorative. `supabase/tests/run.sh` carries the same comment for the
  same reason.
- **An empty glob is a failure.** If the test files are ever moved or renamed, the job fails
  loudly rather than reporting success over zero tests.
- `config.toml` disables realtime, storage and analytics, so the stack that comes up is
  postgres + auth + rest + studio and nothing heavier.

### 1.4 `generated` — the stale-artefact gate

Five committed files are generator **output**, and a stale one compiles perfectly and is wrong:

| File | Generated from | By |
| --- | --- | --- |
| `shared/src/commonMain/kotlin/com/example/vault/shared/design/generated/Tokens.kt` | `shared/design/*.json` | `./gradlew generateTokens` |
| `web/src/lib/styles/tokens.generated.css` | `shared/design/*.json` | same task |
| `web/src/lib/db/database.types.ts` | `supabase/migrations/**` | `tools/gen-types.sh` |
| `worker/src/db/database.types.ts` | same, **byte-identical copy** | same script |
| `supabase/generated/enums.json` | same | same script |

The job checks them in cheapest-first order, so the fastest failure is the one that costs
nothing:

1. **`cmp` the two `database.types.ts` copies.** Not "equivalent" — identical, byte for byte,
   and each must still carry its `GENERATED by tools/gen-types.sh` header. This is the one with
   history: the worker and the contributor web app have to agree about the shape of the
   database, and one generated artefact copied to both is what makes a disagreement a compile
   error instead of a 404 on somebody's birthday. Drift here has already caused one real bug.
2. **`./gradlew checkTokens` alone**, where the staleness comparison is genuine (§1.1).
3. **`./gradlew generateTokens` then `git diff --exit-code`** on both token outputs — the same
   question asked from the other side, which also catches a generator whose own comparison is
   weaker than byte equality.
4. **Start the stack, run `tools/gen-types.sh`, then `git diff --exit-code`** on all three type
   artefacts.

On failure it prints `git diff --stat` and the first 400 lines of the diff, because the diff is
what tells you whether you forgot to regenerate or the *generator* changed.

> **The Supabase CLI version is pinned to `2.117.0`** in the workflow's `env:` block, matching
> the CLI that produced the committed types. `supabase gen types` output is CLI-version
> dependent — a newer CLI reformats the file and this job fails for a reason that has nothing to
> do with the schema. When you bump it, regenerate and commit in the *same* commit.

### 1.5 `ci` — the aggregator

One job that depends on the other five and fails unless all five succeeded. Protect `main` on
this single status, not on five that have to be re-selected in the settings UI every time a job
is added or renamed. `skipped` and `cancelled` count as failures.

### 1.6 Triggers

Both `push` and `pull_request`, unfiltered. A branch with an open PR is therefore built twice.
That is a deliberate trade: restricting `push` to `main` would mean a branch with no PR yet is
never built at all, which is the worse failure for a repository where work lands via long-lived
milestone branches. If the duplicate minutes ever matter, `push: branches: [main]` is the
one-line fix. Superseded pushes are cancelled by the concurrency group; PR runs are not.

Permissions are `contents: read` at the workflow level. Nothing publishes, comments or pushes.

---

## 2. `instrumentation.yml` — nightly and on demand

**This job prints nothing for 8–20 minutes.** That is normal and it is not a hang.
`connectedDebugAndroidTest` gives no incremental output: the emulator boots silently for
several minutes, the app and test APKs install, the suite runs, and only then does anything
appear. A watchdog that reads that silence as a crash will kill it — this has already happened
twice during development. The step timeout is 60 minutes; let it run.

**Triggers:** `workflow_dispatch` (with an `api-level` choice input) and a nightly cron at 02:30
UTC / 08:00 IST. Not `push`, not `pull_request` — the suite is far too slow to sit in front of
every commit, and emulator suites are flaky enough that gating merges on one teaches people to
re-run until green, which is worse than no gate at all. The PR path is guarded by
`:androidApp:compileDebugAndroidTestKotlin` in `ci.yml` instead.

Two GitHub facts worth knowing before you debug a schedule that "isn't firing": a scheduled
workflow only ever runs on the **default branch**, whatever the file on your feature branch
says; and GitHub **disables the schedule after 60 days** of repository inactivity.

**Shape of the job:**

- KVM is enabled explicitly via a udev rule. GitHub's Linux runners expose `/dev/kvm` but not
  to the runner user by default, and without it the emulator falls back to software rendering —
  40+ minutes, or a boot timeout.
- `:androidApp:assembleDebug` and `assembleDebugAndroidTest` run **before** the emulator step.
  Inside it, a Kotlin compile error and an emulator failure look identical in the log, and you
  have paid the boot cost to find out which.
- API level 34 by default, `google_apis`, `x86_64` (SQLCipher ships a native library per ABI;
  the 32-bit image is the slow, badly-supported path), animations and the spellchecker disabled
  — both are classic sources of Compose test flake.
- The report is uploaded on `always()`, not just on failure. On a suite this slow the passing
  report is worth keeping: it is the only record of which tests actually ran.

**Run it at API 26 before a release.** That is the project's `minSdk`, and it is where the
SQLCipher constraint documented in `gradle/libs.versions.toml` actually bites — Android's
platform SQLite is 3.18 at API 26 and the fourteen `ON CONFLICT ... DO UPDATE` upserts in the
sync apply path need 3.24. SQLCipher compiling its own SQLite is what makes them legal; API 26
is where a regression in that would show up. Dispatch the workflow and pick `26`.

The Gradle cache is read-only in this workflow, so a nightly run can never poison the cache the
PR path reads.

---

## 3. Running each job locally

The `Makefile` is the local half of all of this. `make check` is the pre-push gate.

```sh
# The whole gate, as close as one machine gets to CI:
make check

# ci.yml / gradle
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew \
  checkTokens :shared:build :shared:allTests \
  :androidApp:testDebugUnitTest :androidApp:assembleDebug
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :androidApp:compileDebugAndroidTestKotlin

# ci.yml / web
cd web && npm ci && npm run check

# ci.yml / worker
cd worker && npm ci && npx tsc --noEmit && npx vitest run

# ci.yml / database — needs Docker (colima) running
make db-up        # colima + supabase start
make db-test      # db reset, then every supabase/tests/[!_]*.sql
make db-down

# ci.yml / database, WITHOUT Docker — throwaway PostgreSQL 17 cluster, needs
# `brew install postgresql@17`. Weaker: it loads _shim.sql to fake schema auth,
# so it cannot see GoTrue, real JWTs, PostgREST's view of the GRANTs, or storage.
supabase/tests/run.sh

# ci.yml / generated
cmp web/src/lib/db/database.types.ts worker/src/db/database.types.ts
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew checkTokens      # alone — this is the real gate
make tokens && git diff --exit-code -- \
  shared/src/commonMain/kotlin/com/example/vault/shared/design/generated/Tokens.kt \
  web/src/lib/styles/tokens.generated.css
make db-up && make types && git diff --exit-code -- \
  web/src/lib/db worker/src/db supabase/generated/enums.json

# instrumentation.yml — on a real attached device or a running emulator.
# DO NOT run this if anything is watching the terminal on a timeout.
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :androidApp:connectedDebugAndroidTest
```

Two local-only differences to keep in mind. `JAVA_HOME` must be exported by hand or through the
`Makefile` (CI gets it from `actions/setup-java`); and node on the development machine is
currently 26 while CI runs 24, so a failure that reproduces in one and not the other is worth
checking against `.node-version` first.

---

## 4. What CI cannot check, and why

This is the honest part. None of these are oversights, and none of them should be faked with a
stub that makes a green check mean less than it says.

### 4.1 Blocked on credentials the project does not have

| Area | Why CI is blind to it | What would unblock it |
| --- | --- | --- |
| **KMS / envelope encryption** (`TECH.md` §6) | The per-vault data key wrapped by a KMS key needs a real KMS. Wrapping against a hard-coded local key would test the plumbing while asserting the opposite of the security property. | A provisioned KMS key and a CI identity allowed to `Encrypt`/`Decrypt` against it. |
| **Cloudflare R2 media** (`TECH.md` §7.0) | No R2 credentials. Signed short-TTL URLs, lifecycle rules and the no-public-buckets rule are all unexercised. | R2 credentials in repository secrets and a bucket used only by CI. |
| **Deploy of any kind** | No project, no domain, no remote. There is no deploy workflow here at all, on purpose. | §4.2. |

What *is* covered without credentials, and is worth naming so nobody adds a redundant job: the
security **perimeter** is fully tested at the database level. The grant test in
`supabase/tests/` runs on every push and asserts that no security-definer function is
executable by `anon`, `authenticated` or `PUBLIC` unless it was granted on purpose — the class
of bug that was once a real vulnerability here, not one name. The rule that once a reveal is
scheduled it fires (`TECH.md` §7.1, `RUNBOOK.md` §0) is likewise a database property, and it is
tested.

### 4.2 Blocked on a decision only the owner can make

- **The product domain** (`TECH.md` §7.2) is not bought, so there is no host to smoke-test
  against and no `site_url` beyond `127.0.0.1`.
- **The package name is still `com.example.vault`** (`TECH.md` §7.3), and that is deliberate:
  `applicationId` is irreversible after the first Play upload, and Play rejects `com.example.*`
  outright, so it cannot ship by accident. CI must **not** grow a check that asserts the
  placeholder is gone, and must not "fix" it. The rename is a gate before the first upload.
- **There is no git remote.** Consequently no run of either workflow has ever happened. §5.

#### What has to be true of the contributor link

The domain is the owner's decision and nothing here can force it. What *can* be written down in
advance is the spec the link has to meet, because the link is the entire first impression: for 30–60
relatives the product **is** one URL pasted into a WhatsApp group, and `TECH.md` §7.2 already calls
a `*.pages.dev` or `*.supabase.co` address the thing that reads as phishing, loses clicks and
previews badly. Eleven requirements, the last column being the only part of this that is a CI
question.

| # | Has to be true | Checkable |
| --- | --- | --- |
| 1 | A neutral domain the owner controls, on HTTPS with a valid certificate, resolving on both the apex and `www` | smoke test, needs the domain |
| 2 | The path is short and boring — `/c/<token>` — with the token in the **path** and nothing in a query string. Autolinkers truncate and mangle query strings, and a half-pasted `?t=` is an AV003 in front of the whole group | route test, now |
| 3 | The link resolves **forever**, through every later domain move, by permanent redirect (`TECH.md` §7.2: link domains are permanent liabilities, not branding) | smoke test, needs the domain |
| 4 | A preview card exists at all: `og:title`, `og:description`, `og:image`, `og:url`, `twitter:card` | route test, now |
| 5 | Those tags are emitted **only** in the `/c/[token]` page head. Never in `app.html`: a global block would put a preview card on `/r/` and `/v/`, which are the recipient's own words, and a forwarded preview of those is a leak nobody can take back | route test, now — assert `/`, `/r/[token]`, `/v/[vaultToken]` emit none |
| 6 | The image is **static**: one file, same bytes for every collection, no token in its URL, no message content, no recipient name or photo. Absolute `https://` URL (relative fails in most unfurlers), ~1200×630, under ~300 KB, `image/png` or `image/jpeg`, fetchable with no cookies | route test now for the tag shape; the fetch needs the domain |
| 7 | The title and description name **no recipient** and carry **no count** — surprise is the default (`STRATEGY.md` §3 decision 8) and a number turns the thing into a score (`DESIGN.md` §13). They must also be true sentences about what the page asks of the reader | route test, now |
| 8 | No token, and no value read out of `collection_preview`, appears in any tag, including `og:url` | route test, now |
| 9 | `noindex, nofollow, noarchive, noimageindex` and the `no-store` / `no-referrer` headers stay exactly as they are, and `robots.txt` keeps disallowing everything. A crawler **fetch** is not an index entry; the two are unrelated decisions and only one of them is being changed | route test, now |
| 10 | The page is server-rendered, so the tags are in the first response. Unfurlers do not run JavaScript | already true of the route; assert the tags appear in the raw HTML, not after hydration |
| 11 | Fetching the preview burns nothing: `collection_preview` resolves the link with `p_consume = false` (0003 §2, 0008 §1), so a crawler cannot consume a submission slot, and an unfurl must not count as a view anywhere | SQL suite, now (`tests/04` TEST 13b) |

The recipient's photo in the card is a different and much larger thing wearing the same label —
`person` has no avatar column, so it is a migration, an organizer upload path, a token-gated
serving path, and moderation of a third party's image. It is queued, not dropped, and the faceless
header is what `DESIGN.md` §10 and the artboards already assume.

### 4.3 Structurally out of reach

- **iOS.** No Xcode, no iOS source set, and adding one is out of scope (`TECH.md` §9 defers an
  iOS target to Stage 2). The web vault is the v1 mitigation for iPhone recipients.
- **The reveal ceremony as an experience** — timing, feel, whether the animation lands. The
  scheduler's correctness is tested to death; whether the moment *works* is not a CI question.
- **Indic rendering fidelity** (`DESIGN.md` §4.1). The instrumentation suite catches text
  clipping at 200% font scale, which is the failure that actually shipped. It cannot tell you
  that a Devanagari conjunct rendered *correctly* — only a human reading Hindi can.
- **Real GoTrue tokens end to end**, and anything above the database in the auth stack. The
  `database` job gets closer than the local shim does, but it stops at the SQL boundary.
- **pg_cron.** Scheduling in the local stack is not the cloud project's scheduler.

---

## 5. Verified vs. expected

Written in a repository with no remote, so **no workflow run exists**. The distinction below is
the whole point of this section; do not soften it.

**Actually executed and observed while writing these files:**

- Both workflow files parse as YAML, and every `run:` block passes `bash -n` with the GitHub
  expressions substituted out.
- Every action SHA was resolved from its tag through the GitHub API at the time of writing:
  `actions/checkout` v7.0.1, `actions/setup-java` v6.0.1, `actions/setup-node` v7.0.0,
  `gradle/actions` v6.3.0 (both `setup-gradle` and `wrapper-validation`), `supabase/setup-cli`
  v3.0.0, `reactivecircus/android-emulator-runner` v2.38.0, `actions/upload-artifact` v7.0.1.
  Input names were read from each action's own `action.yml` at that tag, not from memory.
- The byte-identity step was run verbatim against the working tree: both copies of
  `database.types.ts` are identical at 37,326 bytes and both carry the generated-by header.
- The SQL harness loop was run against a stubbed `psql`: it skips `_shim.sql`, runs the four
  numbered files, correctly propagates a non-zero psql status through the `sed` rewrite, and
  exits 1 on one failure and 0 on none.
- `./gradlew checkTokens` was run and **failed**, correctly, on a working tree where
  `shared/design/type.json` had been edited without regenerating. The gate bites.
- The `generateTokens`-before-`checkTokens` ordering in §1.1 was read out of
  `./gradlew checkTokens :shared:build --dry-run`.

**Expected to work, but unproven until the first push:**

- Every workflow-level mechanism: triggers, the concurrency groups, the `env` context reaching a
  `with:` block, `needs.*.result` in the aggregator, artefact upload paths, `inputs.api-level ||
  '34'` on a `schedule` event.
- `supabase start` succeeding on a GitHub runner, and the CLI version pin producing types
  byte-identical to the committed ones.
- `psql` being present on the `ubuntu-24.04` image (there is a guarded `apt-get` fallback if it
  is not).
- Gradle's `-Xmx4g` from `gradle.properties` fitting the runner. A private-repo runner has 7 GB;
  if the `gradle` job dies with an OOM or a mysterious exit 137, that is the first thing to look
  at. Note also that `org.gradle.configuration-cache=true` will not persist across jobs unless
  `setup-gradle` is given a `cache-encryption-key`; it still works within a job.
- The entire `instrumentation.yml` emulator path. No emulator was started, no AVD created — the
  API level, image target and boot timeout are conventional choices, not measured ones.

**The first run will be red.** Plan for it. That is not a reason to weaken anything; it is the
normal cost of a workflow that has never had a remote to run against.

---

## 6. When you do create the remote

Not done here — publishing this code is the owner's decision. When it happens:

1. Push. Watch the first `ci` run and fix the wiring, not the checks.
2. Protect `main` on the single `ci` status.
3. Dispatch `instrumentation.yml` once by hand, at API 34, before trusting the nightly.
4. Dispatch it again at API 26 before the first release build.
5. Only then consider adding secrets, and only for the areas in §4.1 that have real accounts
   behind them. A secret that exists but is empty is worse than no job at all.
