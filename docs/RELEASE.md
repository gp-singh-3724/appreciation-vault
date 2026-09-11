# Appreciation Vault — Release

**Audience:** the owner, on the day this actually ships. Nobody else can finish it.
**Companions:** `TECH.md` §7.2 (domains), §7.3 (the package name), §6 (security), §7.0 (free-tier
gotchas); `RUNBOOK.md` for the day after.
**Owns:** `androidApp/proguard-rules.pro`, the release half of `androidApp/build.gradle.kts`,
`androidApp/src/main/AndroidManifest.xml`.

Everything in this document that could be run without the owner's keystore, domain or Play
account **has been run**, and each section says which commands produced which output. Everything
that could not is in §1, marked as a gate, with what it costs.

---

## 0. Where this stands

Green, checked on this machine:

| | |
| --- | --- |
| R8 + resource shrinking | on for release, and the release APK builds through them |
| ProGuard rules | written, and audited against R8's own `seeds.txt` — `proguard-rules.pro` §7 |
| Debug cleartext leaking into release | **structurally impossible** — proven from the packaged APK, §2 |
| `allowBackup` | `false` in the packaged release manifest, with one documented gap, §2 |
| Release signing | wired to a `keystore.properties` that is gitignored and absent; the build fails loudly, §3 |
| A signed AAB | built end to end against a throwaway key, then the key was destroyed, §3.3 |

Blocked on the owner, and only on the owner: **§1**.

**Known and not shipped.** Honestly, because the checklist is only worth anything if it is
complete:

| | Where it stands |
| --- | --- |
| **The recipient's reveal on the web** (`/r/<secret>`) and the **read-only web vault** (`/v/<token>`) | **Wired to real data.** The reveal link is a hash-stored `recipient_link` row (0010) — the organizer mints it from the collection page once the day is booked (`create_recipient_link`), the route resolves it as `service_role` (`resolve_recipient_link`, ids only), the rows come through `open_for_export()` (0006, gated to revealed items, audited), bodies are opened server-side, photos are signed short-TTL R2 URLs. A link is revoked one at a time from the collection page; nothing else is affected. The web vault link is still a signed capability minted by the reveal itself, per open — it has no row and no claim authority, so a key rotation costs a re-open of the reveal and nothing more. **One honest limit remains:** a vault that has been resealed under envelope encryption cannot be opened in production until the KMS wrapper exists (`TECH.md` §6, §1.4 below) — the page then says "not right now" rather than rendering a reveal one card short. Until the reseal pass runs, bodies are plaintext and the path works end to end. |
| **`media_commit`** — the promotion of an uploaded photo from `pending` to `uploaded` | **Wired, both ends.** The web side computes the object's sha256 and calls `public.media_commit(p_media_id, p_content_hash, p_byte_size)` as `service_role` after the words are written (`web/src/lib/server/media/commit.ts`). The function is in `supabase/migrations/0008_release_review_fixes.sql` §6: EXECUTE granted to `service_role` only, plus a transaction-role check, and deliberately **no receipt-bearing overload** — the uploader must never be able to assert their own hash, and `supabase/tests/04` TEST 15 fails if that shape reappears. The web call therefore carries exactly those three arguments (`commit.test.mts` pins the wire shape). On a deployment without 0008 the call logs `media_commit_missing` and the photo stays `pending`, invisible in the reveal; a 42501 logs `media_commit_failed`. Either is a loud error line, and **words are never refused over it.** |
| **Android release string resources** | See §1.4 — a release build without them sends an empty API key. |

**Shipped since the table above was first written, and worth its own paragraph: the recipient
claiming their vault.** `create_collection` mints a person row and a vault for a recipient
who has no account; the reveal shows the messages on the web; and the Android app — the
product — can only sync a vault whose person row is bound to an account. Migration
`0010_vault_claim.sql` closes that. The routes under `/o/account` (`claim`, `recover`,
`handover`, `code`) run against it and either work or fail with a real error; the
"not switched on in this deployment" fallbacks are gone, and so is
`web/src/lib/server/recovery/schema.sql` — 0010 is the one source of truth.

**The trust model, in plain words.** The recipient's proof that the vault is theirs is
*the reveal link*. There is nothing else a person who has never touched the product could
hold. So a claim is: sign in (a magic link to any mailbox, or Google) + present the link
→ the account is bound to that person row. The reveal page offers it as "Keep these in the
app" once the ceremony ends; a handover code from the organizer is the spare key for a lost
link and follows the same rule.

- **A person row is claimed once.** A second claim with the same link — or any link or code
  for the same person — is refused. The link keeps opening the reveal page (it always was a
  read capability on what has revealed); it can never move the vault again. This is what
  stops a leaked link stealing a vault *after* the real recipient has it, and it is not a
  displacement: nothing an organizer mints can take a vault away from a recipient who has
  signed in, not through a stale link and not through a race.
- **Before the first claim, a leaked link *is* claim authority.** Whoever signs in first and
  presents it gets the vault. That cannot be closed by the database, because there is no
  second factor for a person who has never existed to it; inventing one would be theatre.
  It is mitigated *visibly*: the organizer's collection page shows **"claimed by
  \<email\>"** — the one person who knows who the recipient is can see a wrong claim — and the
  organizer can **stop every live link working** — one action revokes all of them, since
  minting another does not retire the earlier ones — and mint a fresh one, before anyone
  signs in with it. A wrong first claim is then a support conversation with an audit trail
  (`recovery_event`), and the recovery-code door is how support moves the vault to the right person.
- **Nothing is shown before the bind, and nothing a claimant did not claim.** `claim_vault`
  returns ids; every read afterwards is RLS on the row that was just bound. A claimant
  cannot choose which vault — the link names exactly one.
- **A fresh account with content in it is never merged away.** If the mailbox the recipient
  signed in with already holds a vault with things in it, the claim refuses and says what to
  do (sign in with a fresh address and present the link again). Nothing moves silently.
- **What it does not cover:** a compromised mailbox *after* the claim (the mailbox is the
  session — GoTrue's boundary; the recovery code exists so losing it is survivable), and the
  organizer reading revealed items through a link they minted (true before 0010 as well; the
  link is not widened).

**Verified on this machine, 2026-09-11, against `vite dev` + the local Supabase stack with 0010
applied**, driving the real routes with curl and reading the magic links out of Mailpit:
organizer signs in → creates a collection → (state set to `revealed` by hand, the clock's job)
→ mints the recipient link from the collection page (64-char secret, shown once; a `recipient_link`
row, `kind=reveal`) → `/r/<secret>` 200, a wrong secret 404 → a signed-out recipient follows
"Keep these in the app", is sent through sign-in and lands back on `/o/account/claim?token=…`
→ one POST binds the vault (`person.auth_user_id` = the recipient's `auth.users.id`,
`recovery_event` has `link_issued` then `claim_redeemed`, `recipient_link.claimed_at` set) and
redirects to `/o?claimed=1` → the organizer's collection page reads **"claimed by
rec-…@example.test on 11 September."** → a third account presenting the same link gets 400
"Somebody has already signed in to that vault…" and the binding is unchanged → the recipient
presenting it again gets "already on this account" → the reveal still opens for them and no
longer offers the claim → the organizer revokes the link and `/r/<secret>` is 404 → on a second
collection, a handover code (AVH-…, typed in lower case) binds the same way and the organizer
page says "handover code you gave them" → the code presented by a third account is refused →
the normalised code never opens `/r`. `cd web && npm run check`: 0 errors; `make web-test`:
73 pass.

---

## 1. The gates. Nothing ships past these

They are listed in the order they bite, not in order of effort. §1.0 bites first and is the only
one here that is not about the store at all — it is about a phone ringing at 3am. Of the rest,
§1.1 and §1.2 are the ones `TECH.md` calls out, and §1.3 is calendar time and is the reason to
read this now rather than in the week you want to launch.

### 1.0 The crisis directory — dial it, or ship fewer regions

**This gate bites earlier than every other one in this document: before the first build that
reaches a human who is not its author, closed testers included.** Not at upload. The reason is
`IDEA.md` §6: someone opens this product at their genuine worst, and a dead crisis line is worse
than no crisis line — they reach the end of their tolerance for trying, and the product told them
that was where to go.

The list lives in exactly one file,
`shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt`. Android reads
it directly; the web vault reads `web/src/lib/safety/crisis-directory.generated.ts`, which is
emitted from it and which `CrisisDirectoryEmitTest` fails the build over if the two disagree. One
list, one verification pass, one quarterly diff.

**Every row carries its own evidence**, as data and not as a comment: the organisation's own page
the claims were read off (`page`), the date they were read (`pageReadOn`), and the date a human
last dialled or texted it from the country it is listed under (`dialledOn`).

#### What a FAILED verification does to the row

Three outcomes, and "leave it and make a note" is not among them:

1. **The page contradicts the row → the row changes to what the page says**, with the old value
   named in a comment beside it so the next reader can see what moved. Two rows changed this way
   on 2026-09-11 and both were live hazards: `ie-text-about-it` was texting the keyword `HELLO`
   when spunout's own page says "Text TALK to 50808 to begin" (a wrong keyword is a text into
   silence), and `in-aasra` was dialling `+91 98204 66726`, which AASRA's own contact page lists as
   the mobile of a named member of staff, not the helpline — their 24-hour line is `022-27546669`.
2. **The hours are narrower than claimed → the `availability` string is downgraded to what a
   caller actually gets**, never the other way round, and never a press release's number. `in-icall`
   claimed "Monday to Saturday, 10am to 8pm"; iCall's own page says 8:00am to 9:00pm, so the row
   now says that. "Day and night" is a claim about staffing at 4am and is the single likeliest
   thing in this file to be wrong — `in-aasra`, `in-vandrevala` and `in-sneha` all rest on it.
3. **Nobody can read the organisation's own page → the row is withheld.** It stays in the file
   with the reason written on it, and `CrisisDirectory.listingFor` filters it out of every
   listing, on both platforms, so it cannot reach a screen by being forgotten. Three rows are
   withheld today: `in-tele-manas` (the government page serves a JavaScript shell and, on
   2026-09-11, an incomplete TLS chain), `in-kiran` (the department's own pages do not state the
   number or its hours), and `sg-sos` (`sos.org.sg` answers HTTP 503 to the whole region the check
   ran from). Singapore therefore ships with the worldwide directories and nothing else.

Removing a row or withholding one is always allowed and is often right. **Shipping fewer verified
regions is the safe outcome**: `find-a-helpline` and `befrienders-worldwide` are appended to every
region's list, including `INTERNATIONAL`'s, so no screen is ever empty. Shipping eight regions of
remembered numbers is the unsafe one.

#### The three tiers, and where they stand

| Tier | Who | State |
| --- | --- | --- |
| Every non-India row read off the organisation's own current page, page and date recorded on the row | done, 2026-09-11 | **DONE.** 14 rows. Two corrected, one renamed (`nz-1737`: their own site titles itself 1737), one language claim dropped (`in-sneha` claimed Tamil and English; their page does not), one description narrowed to the directory's own words (`find-a-helpline`) |
| **Dial every Indian number, from an Indian phone.** India is the first market and the list most likely to be used | **OWNER** | **NOT DONE.** `dialledOn` is null on all four shown Indian rows |
| **One call each from the §1.3 closed testers**, who are already in their own countries and already sitting for 14 days | **OWNER** | **NOT DONE.** `dialledOn` is null on all eleven non-India phone and text rows |

**UNVERIFIED BY PHONE — the whole list, today.** Not one number in this product has been dialled.
`CrisisDirectoryTest.nothingHasBeenDialledYetAndTheFileSaysSo` pins that fact in both directions,
so the ledger cannot drift from the data: `in-aasra`, `in-vandrevala`, `in-icall`, `in-sneha`,
`us-988`, `us-crisis-text-line`, `us-trevor`, `uk-samaritans`, `uk-shout`, `ca-988`,
`au-lifeline`, `au-beyond-blue`, `nz-1737`, `ie-samaritans`, `ie-text-about-it`. The two
`find-a-helpline` / `befrienders-worldwide` links were opened on 2026-09-11 and carry that date;
opening a link is the whole test for a `Web` row.

#### Doing the pass

For each row: dial it from the country it is listed under. Confirm a human answers, confirm the
stated hours at the hour the row claims, confirm it is free or write the cost into the row. Text
every short code **with the keyword exactly as written** and confirm the reply arrives. Then, per
row:

```sh
# 1. in CrisisDirectory.kt, add the date to the row you just called:
#       verification = CrisisVerification.page(url = "…", on = "…", dialledOn = "2026-09-20"),
# 2. take its id out of `undialled` in CrisisDirectoryTest — the same commit, or the test says so
# 3. if a withheld row is now verified, give it a real page date and move its id from
#    `withheld` to `pageVerified`, then regenerate the web copy:
AV_CRISIS_EMIT=1 JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :shared:allTests
./gradlew :shared:allTests      # now a check again, not a write
make web-test                   # the web side proves the two files still agree, with no JDK
```

A region whose rows are still undialled at the moment a stranger can install the build has two
honest options and no third: dial them, or delete them and let that region fall back to the
worldwide directories.

The Hindi on this screen is gated with it. `values-hi/strings.xml`'s own header says DRAFTED HINDI
— NOT REVIEWED BY A NATIVE SPEAKER and names the crisis block as needing that read on the same
pass, and `web/src/lib/safety/copy.ts` inherits exactly that status.

#### The quarterly re-check

This file rots silently. Charities lose funding, numbers are renumbered, short codes are handed
back.

**Next re-check due: 2026-12-11.** Put it in a calendar, not in a resolution. Each time: repeat the
page read for every row, repeat the dial for anything whose hours or ownership look different,
move `pageReadOn` forward on every row you actually re-read — the date is a claim about when
somebody looked, so never advance one you did not — and re-run the two commands above. A row whose
`pageReadOn` is more than two quarters old should be treated as suspect: it is, by then, a
remembered number again.

### 1.1 The package name — `com.example.vault` → a real one

Play **rejects** the `com.example` prefix at upload. That is exactly why it is there
(`TECH.md` §7.3): a placeholder that fails loudly beats one that quietly becomes permanent, and
`applicationId` is **irreversible after the first upload**.

It cannot be picked now, because it should derive from the neutral domain in §7.2, which is not
bought yet.

When it is, the rename is a find-and-replace plus two fields, not a refactor:

```sh
# 1. the two fields that decide it, in androidApp/build.gradle.kts
#      namespace     = "com.example.vault"
#      applicationId = "com.example.vault"
# 2. every package/import across the repo
grep -rl 'com\.example\.vault' --include='*.kt' --include='*.kts' --include='*.sq' \
    --include='*.xml' --include='*.pro' --include='*.json' . | wc -l
# 3. the directories under each source root have to move to match
```

Two things to know before doing it:

- **`androidApp/proguard-rules.pro` needs no edit.** Every rule in it is written against a
  library type (`androidx.work.ListenableWorker`) rather than against our package, specifically
  so the rename cannot break the release build in a way that only shows up at runtime.
- **The instrumentation suite hardcodes the data directory** in a comment
  (`/data/data/com.example.vault`) and `testOptions` depends on that directory persisting between
  test methods. Re-run the on-device suite after the rename, not before.

### 1.2 The privacy-policy URL

Required by Play for every app since 2022-07-20, and it must be a real, publicly reachable URL,
live before the store listing is submitted. It needs the domain from `TECH.md` §7.2 — which the
policy URL shares with the API host, and which §7.2 classes as **must never change**, because it
is baked into builds.

Two things about the content, which are product decisions and not legal boilerplate:

- **`TECH.md` §6 is explicit and it must be obeyed here.** With KMS-held keys the truthful claim
  is *"we don't read your messages,"* **not** *"we can't."* Only E2EE buys the second sentence,
  and it is Stage 3. Do not let the policy — or the store listing — say the stronger thing.
- **Play's Data safety form has to match the policy and the code**, and it is a separate form
  from the policy. What the app actually does today: no ads, no analytics SDK, no content
  analytics (`IDEA.md` §6.3), message content never logged (`TECH.md` §6), photos taken through
  the Photo Picker so no media permission is ever requested. That is an unusually easy form to
  fill in honestly — fill it in honestly.

### 1.3 The Play account's own testing requirement — 14 days of calendar

Checked against Play Console Help on 2026-09-10:

> "at least 12 testers must be opted in to your closed test when you apply for production access,
> and they must have been opted in continuously for the preceding 14 days"

Applies to **personal** Play Console accounts **created after 2023-11-13**. Organization accounts
are not subject to it. `TECH.md` §10 flags this as unconfirmed for this account — **confirm it
before anything else in this document**, because if it applies:

- it is **two weeks of wall-clock** between "the build is finished" and "anyone can install it
  from the store", and no amount of engineering shortens it;
- "testers who opt in, test for fewer than 14 days, and then opt out do not count", and any break
  in continuous opt-in **resets the 14-day clock** — so recruit 14 or 15 people for 12 slots;
- `TECH.md` §7.0 has already costed the pilot at **$0/month**, so the constraint is this rule and
  your time, nothing else.

Two free-tier traps that bite specifically *because* the test runs for 14 days, both from
`TECH.md` §7.0: a Supabase free project **pauses after 7 days of inactivity** — a quiet weekend
during a closed test means a tester hits an error — and free projects have **no automated
backups**. Keep a cron ping alive or go Pro before the test starts, not during it.

### 1.4 The rest of what a release build still points at

Not gates on the *upload*, but the app is not usable without them, and all of them are deliberately
out of scope for the work that produced this document:

| | Today | Needs |
| --- | --- | --- |
| `API_BASE_URL` (release) | `https://api.invalid` — RFC 2606, can never resolve | the §7.2 domain |
| Media storage | — | R2 credentials |
| Envelope encryption | — | a real KMS (`TECH.md` §6) |
| `supabase_anon_key` (string resource) | **absent** | the project's anon (publishable) key, in `androidApp/src/main/res/values/` — see below |
| `google_server_client_id` (string resource) | **absent** | the Supabase-configured **web** OAuth client id, same file — see below |

`api.invalid` is the same fail-loud pattern as the package name: a release build wired to the
wrong host dies at the first request instead of quietly talking to a placeholder that happens to
exist. It is in `androidApp/build.gradle.kts`, in the `release` build type.

**The two string resources are not optional, and their absence is quiet.** `AuthConfig.from()`
(`androidApp/src/main/kotlin/com/example/vault/android/auth/AuthConfig.kt`) resolves both by
*name* — `resources.getIdentifier("supabase_anon_key", "string", packageName)` — so that the
auth code compiles whether or not `res/values/` has grown them. In a **debug** build a missing
`supabase_anon_key` falls back to Supabase's published local demo key, which is why the emulator
works with no setup. In a **release** build there is no fallback: the key resolves to `""` and
**every request goes out with an empty `apikey`**, which Supabase answers with 401. Nothing
crashes, nothing logs a config error; sign-in just fails. Neither resource exists in
`strings.xml` today. Add them before §4:

```xml
<!-- androidApp/src/main/res/values/keys.xml — gitignore it if the values are per-environment -->
<resources>
    <string name="supabase_anon_key" translatable="false">eyJ…</string>
    <string name="google_server_client_id" translatable="false">…apps.googleusercontent.com</string>
</resources>
```

`google_server_client_id` may legitimately be absent — the Google affordance is then not offered
and email sign-in carries on its own — but it is the **web** client id, not the Android one, or
Supabase rejects the token with a bad-audience error and nothing more helpful.

**The R8 implication, which `proguard-rules.pro` gets wrong.** Its §6 states that "nothing in this
app resolves a font, drawable or string by name at runtime, so `isShrinkResources = true` has no
dynamic lookup to miss" and that a `getIdentifier(...)` call anywhere would need a `tools:keep`.
`AuthConfig` **is** that call. Resource shrinking traces `R.string.*` references and these two
resources are never referenced by id, so the shrinker is entitled to strip them — at which point
`getIdentifier` returns 0 and the release build behaves exactly as if the resource were missing:
empty key, silent 401. Whether AGP's shrinker actually drops them depends on its string-name
heuristics, which is not a thing to rely on for the credential every request carries. Before the
first release build with real values, either:

- add `androidApp/src/main/res/raw/keep.xml`:
  `<resources xmlns:tools="http://schemas.android.com/tools" tools:keep="@string/supabase_anon_key,@string/google_server_client_id" />`,
  **or**
- change `AuthConfig.stringResource()` to reference `R.string.supabase_anon_key` directly once the
  resources exist, and delete the `getIdentifier` path along with the paragraph in
  `proguard-rules.pro` that says it does not exist.

Then verify from the artifact, the way §2.1 does: `aapt2 dump resources` on the release APK must
list both string names.

---

### 1.5 The web deploy's bindings

`web/wrangler.jsonc` declares every binding the code reads — two KV namespaces
(`AV_RATE_LIMIT`, `AV_IDEMPOTENCY`) and the private R2 bucket (`MEDIA_BUCKET`) — with
placeholder ids, and `web/src/lib/server/bindings.test.mts` (`make web-test`) fails if the code
ever reads a binding that file does not declare. `wrangler deploy` refuses until the ids are real:

```sh
cd web
npx wrangler kv namespace create AV_RATE_LIMIT      # paste each id into wrangler.jsonc
npx wrangler kv namespace create AV_IDEMPOTENCY
npx wrangler r2 bucket create appreciation-vault-media   # bucket_name in wrangler.jsonc; NEVER public
```

The secrets (`wrangler secret put`) are listed at the bottom of that file. `SUPABASE_SERVICE_ROLE_KEY`
is among them now: the reveal and the media commit need it, and `web/src/lib/server/service_role.ts`
is the one file that confines it.

---

## 2. The release/debug boundary, and how to re-check it

### 2.1 Cleartext cannot reach a release build

The emulator needs `http://10.0.2.2:54321` in cleartext, because that is the host loopback where
the local Supabase stack listens and it terminates no TLS. Production must permit cleartext
nowhere.

The design is structural rather than careful: `networkSecurityConfig` is declared **only** in
`src/debug/AndroidManifest.xml`, and the config it points at exists **only** in
`src/debug/res/xml/`. A source set that is not part of the release variant cannot be merged into
the release manifest, so this cannot be leaked by forgetting to remove something.

Verified from the packaged artifacts, not from the source:

```sh
BT=/opt/homebrew/share/android-commandlinetools/build-tools/37.0.0
$BT/aapt2 dump xmltree --file AndroidManifest.xml \
    androidApp/build/outputs/apk/release/androidApp-release.apk \
  | grep -iE 'networkSecurityConfig|allowBackup|usesCleartextTraffic|debuggable'
```

Release APK prints exactly one line:

```
A: android:allowBackup(0x01010280)=false
```

The same command against the debug APK prints three, and the contrast is the whole point:

```
A: android:debuggable(0x0101000f)=true
A: android:allowBackup(0x01010280)=false
A: android:networkSecurityConfig(0x01010527)=@0x7f120001
```

Re-run this after any manifest change. It takes four seconds and it is the only check that reads
what actually shipped.

### 2.2 `allowBackup="false"`, and the one thing it does not cover

The reasoning is in the manifest itself, at length. In short: the on-device vault is a SQLCipher
database whose key is hardware-backed in the Android Keystore and cannot leave the device, so a
cloud backup of it is a blob nothing anywhere can ever open — worse than useless, because it
looks like a backup. `TECH.md` §6.3 says the on-device copy is the one an attacker reaches;
copying it to Drive adds a place to steal it from and buys nothing. Durability (C3) is
server-side plus export.

**The gap, which is real and is not fixed.** Google's Auto Backup documentation says that for
apps targeting Android 12+, "on devices from some device manufacturers, specifying
`android:allowBackup="false"` disables cloud-based backup and restore … but doesn't disable
device-to-device transfers". This app targets 36. So on some OEM devices a phone-to-phone
transfer still copies `vault.db` across.

Severity, honestly: low, and it is not data loss. The Keystore key does not transfer, so
`VaultKeyStore.unseal()` fails on the new device, `VaultDatabaseFactory.driver()` takes its
`discardExistingDatabase` path, and `SyncSession.start` does a full resync from the server. The
user lands in the right place. What is left is an unopenable encrypted blob on one extra device,
with no upside.

**Fix it before the closed test.** Either:

```xml
<!-- androidApp/src/main/res/xml/data_extraction_rules.xml -->
<data-extraction-rules>
    <cloud-backup><exclude domain="root" /></cloud-backup>
    <device-transfer><exclude domain="root" /></device-transfer>
</data-extraction-rules>
```

plus `android:dataExtractionRules="@xml/data_extraction_rules"` on `<application>` — or, better if
the storage layer is being touched anyway, move `vault.db` and the blob store into
`getNoBackupFilesDir()`, which the same documentation excludes from **every** transfer mode with
no XML at all.

---

## 3. The keystore

### 3.1 What the build does today

`androidApp/build.gradle.kts` reads `keystore.properties` — from `androidApp/`, then from the
repo root. Both that file and `*.jks` are gitignored (`.gitignore` lines 9–10), and neither is
in this repository.

If the file is missing or incomplete, **no signing config is attached at all**. It specifically
does *not* fall back to `signingConfigs.getByName("debug")`, which is the common shape and the
wrong one: a debug-signed release installs, runs, and looks finished, and can then never be
uploaded to Play nor updated on any device that already has it.

Instead `packageRelease` fails. Actual output, from this machine:

```
* What went wrong:
Execution failed for task ':androidApp:packageRelease'.
> Cannot package a release build: no release signing key.

  This is intentional. A release APK/AAB is NEVER signed with the debug key here,
  because a debug-signed release installs and runs and then can never be uploaded
  to Play or updated on any device that already has it.

  Looked for: /Users/…/appreciation-vault/androidApp/keystore.properties
    → the file does not exist.

  Fix: docs/RELEASE.md §3. Both keystore.properties and *.jks are gitignored;
  neither must ever be committed.

  R8 and resource shrinking already ran and succeeded — only the signing step is
  blocked, so `assembleRelease` is still the way to prove the ProGuard rules build.
```

The failure hangs off **packaging**, not off configuration, on purpose: `assembleRelease` still
runs compile → R8 → resource shrink → resource optimise → ART profile first. So anyone without a
keystore — CI, or an agent working on this repo — can still prove the ProGuard rules are correct.
That is the intended everyday use of the task.

### 3.2 Creating the real one

Once, ever. This key is the app's identity for its whole life.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21

"$JAVA_HOME/bin/keytool" -genkeypair -v \
  -keystore ~/keys/appreciation-vault-upload.jks \
  -alias upload \
  -keyalg RSA -keysize 4096 \
  -validity 10000 \
  -dname "CN=…, O=…, C=IN"
```

Then, at `androidApp/keystore.properties` — gitignored, never committed, never pasted into a
chat or a ticket:

```properties
storeFile=/Users/you/keys/appreciation-vault-upload.jks
storePassword=…
keyAlias=upload
keyPassword=…
```

`storeFile` may be absolute (as above) or relative to the repo root. Any of the four missing, or
a `storeFile` that does not point at a real file, produces the §3.1 failure with a line saying
which.

**Back it up somewhere that is not this laptop, today.** Enrol in Play App Signing at the first
upload so this becomes the *upload* key and Google holds the app signing key — that is what makes
a lost upload key recoverable through support instead of terminal. Without it, losing this file
means the app can never be updated again, by anyone, ever.

### 3.3 It has been proven to work

Not "should work". A throwaway 2048-bit key with a 1-day validity was generated into the
scratchpad, pointed at by a temporary `androidApp/keystore.properties`, and:

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :androidApp:bundleRelease :androidApp:assembleRelease
# BUILD SUCCESSFUL in 3m 18s
```

Both artifacts came out signed:

```
$BT/apksigner verify --print-certs androidApp/build/outputs/apk/release/androidApp-release.apk
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v1 scheme (JAR signing): false          # off on purpose — minSdk 26
V3.0 Signer: certificate DN: CN=throwaway, …           # NOT the Android debug key
```

The keystore and the properties file were then deleted, and `assembleRelease` was re-run to
confirm the §3.1 failure returns. Drop a real keystore in and the same path runs.

---

## 4. Building the artifacts

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21     # `java` is not on PATH; every Homebrew JDK is keg-only

./gradlew :androidApp:bundleRelease               # the .aab — this is what Play takes
./gradlew :androidApp:assembleRelease             # the .apk — for sideloading to a tester
```

New apps must be uploaded as an **App Bundle**; Play has not accepted APKs for new apps since
August 2021. The APK is for handing to someone directly.

Measured on this machine:

| | |
| --- | --- |
| `androidApp-release.apk` | 26.2 MB (debug, unminified: 40.9 MB) |
| `androidApp-release.aab` | 16 MB |

Most of that is type, not code: four **full variable** faces, deliberately not subset
(`DESIGN.md` §4.1 — naive subsetting strips GSUB/GPOS and Devanagari then renders the *wrong*
glyphs rather than missing ones) and deliberately `noCompress`'d. Play's per-device delivery from
the AAB is what makes this fine; do not "fix" the size by subsetting the fonts.

**Bump `versionCode` before every upload.** It is `1` in `androidApp/build.gradle.kts`, alongside
`versionName = "0.1.0"`. Play rejects a re-upload of a `versionCode` it has already seen, and
that rejection arrives after the whole upload.

### 4.1 The deobfuscation map is already inside the bundle

R8 renamed everything, so a raw crash report is unreadable. Two facts, both checked:

- `bundleRelease` embeds the map in the AAB itself, at
  `BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map` (37.6 MB in the build that
  was measured). Play picks it up from there — **no manual upload step** for the bundle path.
- The release build writes **two** standalone maps into
  `androidApp/build/outputs/mapping/release/`, and they are not interchangeable:
  `mapping.prt` (4.5 MB, R8's partition-map format — a zip, read with `retrace`) and
  `mapping.txt` (37.6 MB, the standard plain-text R8 mapping file, header
  `# compiler: R8` / `# compiler_version: 9.3.16`, expanded from the partition map by AGP's
  `mergeReleaseComposeMapping`, which is why it lands a few seconds after R8 finishes). If Play
  Console ever asks for a deobfuscation file to be uploaded by hand, **upload `mapping.txt`** —
  that is the format the Console accepts; the `.prt` zip is for local `retrace` runs, not for
  Play. Confirm in **Play Console → App bundle explorer → Downloads** that a deobfuscation file
  is listed against the upload; if it is not, that is the thing to chase, before the first crash
  rather than after.

`proguard-rules.pro` §1 keeps `SourceFile` and `LineNumberTable` so line numbers survive, and
`-renamesourcefileattribute` blanks the file names so the APK does not ship a listing of the
source tree. That combination is what makes a tester's crash actionable.

---

## 5. The upload, in order

Do §1 first. Everything below assumes the package name is real, the policy URL is live, and the
account's testing requirement is known.

1. **Play Console → Create app.** Name, default language, app/game, free/paid. **Free is
   irreversible** — an app published as free can never be made paid. The product is free
   (`STRATEGY.md` §3, decided 2026-09-11), so free is correct here; know that it is one-way.
2. **Set up → App access.** The vault needs an account. Provide working credentials for a review
   account, or review bounces.
3. **Policy → App content**, in this order, because later ones depend on earlier ones:
   privacy policy URL (§1.2) → ads (none) → content rating questionnaire → target audience
   (not children) → data safety (§1.2) → news/COVID/financial declarations (all no).
   No sensitive-permission declaration is needed: the app requests `INTERNET`,
   `ACCESS_NETWORK_STATE` and `VIBRATE` only. There is no `READ_MEDIA_IMAGES` because photos come
   through the Photo Picker — which is a product decision (`DESIGN.md` §1.2) that also removes an
   entire Play declaration form.
4. **Testing → Closed testing → create a track**, upload the `.aab`, add release notes.
   Enrol in **Play App Signing** at this first upload (§3.2).
5. **Add testers.** An email list or a Google Group. Send the opt-in link. Twelve who stay
   opted in for fourteen unbroken days (§1.3) — recruit more than twelve.
6. **Wait out the 14 days.** During them: watch the reveal-scheduler heartbeat, not the error
   rate (`TECH.md` §7.1 — a dead worker produces a perfectly clean error rate), and keep the
   Supabase project from pausing (§1.3).
7. **Apply for production access.** A questionnaire about how the test went; a real answer is
   expected.
8. **Production → Create release.** Start at a **staged rollout**, not 100%.

## 6. After the first upload

- **Never lose the keystore.** §3.2.
- **`versionCode` only ever goes up.** §4.
- **`applicationId` is now permanent.** §1.1 — this is the last moment it was changeable, and it
  has passed.
- **Watch the heartbeat, page on `needs_attention`.** `RUNBOOK.md` §2 and §3 are the pages for
  the two failures that actually matter, and the reveal scheduler is the highest-consequence
  component in the system (`TECH.md` §7.1).
- **First real cost line is Supabase Pro at $25/month.** `TECH.md` §7.0 — worth taking as soon as
  strangers' vaults are on it, rather than waiting to be forced.

---

## 7. The pre-upload checklist

```
[ ] every crisis number dialled from its own country, and
    every short code texted with its keyword; anything
    still undialled either dialled or deleted. This one
    bites before the closed test, not before the upload    §1.0   OWNER
[ ] package renamed off com.example, everywhere            §1.1   OWNER
[ ] privacy policy live at a stable URL                    §1.2   OWNER
[ ] API_BASE_URL points at the real host, not api.invalid  §1.4   OWNER
[ ] support address decided and set — a role mailbox on
    the §7.2 domain, never a personal one. Nothing in any
    build carries an address today, deliberately: the
    recipient-facing copy says "tell us" and "that is a
    conversation", and this is the line that makes those
    sentences answerable                                   §1.4   OWNER
[ ] the hosted project's magic-link template is
    supabase/templates/magic_link.html, not GoTrue's
    default — one mail reaches both the organizer and a
    recipient claiming a dead parent's messages            §0     OWNER
[ ] supabase_anon_key + google_server_client_id string
    resources present, kept through resource shrinking,
    verified with aapt2 on the release APK                 §1.4   OWNER
[ ] wrangler.jsonc: both KV ids + the R2 bucket real;
    secrets set                                            §1.5   OWNER
[x] vault claim path shipped: 0010 applied, /o/account
    routes live against it, recovery/schema.sql deleted     §0
[ ] Play account testing requirement confirmed             §1.3   OWNER
[ ] data_extraction_rules.xml, or no-backup dir            §2.2
[ ] keystore created, backed up off this laptop            §3.2   OWNER
[ ] versionCode bumped                                     §4
[ ] release manifest re-checked with aapt2                 §2.1
[ ] JVM + on-device + worker + SQL suites green
[ ] a release build installed on a real phone and opened —
    debug proves nothing about an R8'd build               proguard-rules.pro, header
```

That last line is not a formality. Everything `proguard-rules.pro` protects — a JNI lookup, a
class WorkManager instantiates from a string, a serializer resolved by name — is invisible in
every debug build and in every test on this machine. One cold start of a signed release build on
a real device is the only check that covers it.
