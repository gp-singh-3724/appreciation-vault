# Appreciation Vault

A private vault of appreciation, written by the people who love you, opened on
the days you need it.

Someone who cares about the recipient sets up a vault and invites their people.
Each contributor writes one message — guided by a prompt so they write something
specific rather than "you're amazing" — and those messages are sealed until a
moment that matters: a birthday, a hard week, or simply the day the recipient
opens the app because they need to hear something true.

**Status: pre-release.** The full v1 surface is built and tested, but nothing is
deployed and no real vault has ever been created. See *Outstanding* below.

## Why it is shaped this way

Three problems decide almost every design choice, and they are documented in
`docs/IDEA.md`:

1. **Acquisition** — nobody writes appreciation unprompted. An organizer asks,
   and the ask carries a prompt.
2. **Retrieval at the moment of need** — a vault you have to remember is a vault
   you never open when it would help.
3. **Praise backfiring** — generic praise read in a low moment reads as a lie.
   Specificity is the whole mechanism, which is why `docs/PROMPTS.md` exists.

Two consequences worth knowing before reading the code:

- **Privacy is the product** (`docs/IDEA.md` §6.3). The on-device vault is
  SQLCipher-encrypted; server rows are envelope-encrypted per vault with the AAD
  bound to `(vault_id, item_id, key_version)`, so a row cannot be moved between
  vaults by an `UPDATE`.
- **No counters, badges, streaks, dots or feeds** — anywhere, ever
  (`docs/DESIGN.md` §13, "the constitution"). Nothing in the build enforces this;
  it is a product rule that review checks by hand. What *does* fail the build is
  `build-logic/tokens`: light/dark key parity, any colour maths in the generator,
  and WCAG AA contrast — `docs/DESIGN.md` §5.2 warns the warm palette fails
  quietly, so the gate makes it loud.

There are no payments and no AI in the product.

## Layout

| Path | What |
|---|---|
| `docs/` | The six specification documents. **Authoritative** — code conforms to them, not the reverse. |
| `shared/` | Kotlin Multiplatform: model, sync, surfacing engine, crypto. `androidTarget()` only today. |
| `shared/design/*.json` | Authored design tokens. Generated to Kotlin and CSS by `build-logic/tokens`. |
| `androidApp/` | Compose vault app. |
| `web/` | SvelteKit: contributor flow, reveal, read-only vault. |
| `worker/` | Cloudflare Worker: the scheduled-reveal poller. |
| `supabase/` | Migrations, RLS, functions, and the pgTAP suite. |
| `tools/demo/` | Scripts that drive the emulator tour. |

## Running it

`make help` lists everything. The short path:

```sh
make doctor     # checks JDK 21, Android SDK, Supabase CLI before anything else
make setup
make db-reset   # applies every migration to a local stack
make check      # tokens, contract, JVM, web, worker
make db-test    # the pgTAP suite
```

`make doctor` exists because three things reliably go wrong on a fresh machine:
every Homebrew JDK is keg-only so Gradle self-resolves to an unsupported
version, two Android SDK roots disagree about which has `cmdline-tools`, and the
local Supabase stack wants ~6 GiB of images. The `Makefile` pins `JAVA_HOME`
itself rather than writing it into `~/.gradle/gradle.properties`, so it cannot
force JDK 21 onto your other projects.

The Android emulator cannot reach a local Supabase (`localhost` is the
emulator). Run the app against a hosted dev project; keep the local stack for
schema work.

## Tests

Four suites, all green as of the last commit. `.github/workflows/ci.yml` runs
them as four jobs (gradle, web, worker, database); `instrumentation.yml` carries
the on-device run.


- **pgTAP** — 112 assertions over RLS and the definer functions. Generated types
  describe columns, not row access, so RLS gets its own tests. Two are
  load-bearing: no unintended anon-executable definer function, and a spent
  invite link cannot re-claim a vault after account deletion.
- **JVM** — 315, mostly the surfacing engine and the sync cursor as pure
  functions.
- **Web and worker** — `svelte-check` clean, `tsc` clean, vitest green.
- **On-device** — 29 instrumentation tests. The one that matters most is
  `ANoteSurvivesAProcessRestartTest`; `OfflineVaultOpensAndReadsTest` runs with
  the stack genuinely stopped, which is the only way it proves anything.

## Outstanding

Owner decisions, not engineering work:

- A neutral domain (`docs/TECH.md` §7.2 keeps the baked-in identifier separate
  from the company name on purpose).
- A hosted Supabase project in Mumbai — **the region is permanent at creation.**
- Sign-in: a Resend key or a Google client id.
- The crisis helpline numbers in
  `shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt`
  must each be dialled and confirmed before anyone sees them. `docs/FEATURES.md`
  §4.6 requires them one tap away; a number that rings nowhere is worse than no
  number.

Known and unfixed: a pre-existing flake in `web/src/lib/server/reveal/token.test.mts`
(roughly one run in five); `KeepButton` advertises a `contentDescription` while
disabled; SMS crisis rows show the number but the keyword lives only in the
`sms:` href.

## Licences

Application code is proprietary and unreleased. Bundled fonts are SIL Open Font
License 1.1 — see `THIRD-PARTY-FONTS.md`.
