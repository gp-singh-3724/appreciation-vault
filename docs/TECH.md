# Appreciation Vault — Technical Architecture

**Status:** Stack decided 2026-09-08.
**Read first:** `STRATEGY.md` (staging), `FEATURES.md` (object model, §3).
**Companion:** `DESIGN.md` — design system. Note §12 there: tokens live in `shared/design/`.

---

## 1. The four constraints that determine everything

**C1 — The vault must work offline.** Someone is low at 3am on a bad connection. A spinner at
that moment is total product failure. Local database is the read source of truth; the network is
an optimisation. This is not a performance concern, it is the core requirement.

*This is tractable:* the vault is append-mostly, the owner is the sole writer of their own
content, and received items are server-authoritative. Conflict resolution is near-trivial.

**C2 — Storage problem, not compute problem.** Request volume is negligible even at scale — a
collection is 5–40 people writing over two weeks. But media is heavy, permanent, and grows
monotonically because vaults are never deleted. **Egress, not storage, is what would kill you**,
which is why media goes on R2 (zero egress) rather than S3.

**C3 — Durability is the product promise.** "This will be here when you need it" *is* the pitch.
Data loss is existential, not an incident. Cross-region backup and always-available export are
features, not ops hygiene.

**C4 — Solo developer.** Managed everything. Nothing that needs patching at 2am.

---

## 2. Decisions

| Area | Decision |
| --- | --- |
| Market | **Both India and global** — see §3 for how this is staged |
| Backend | **Postgres (Supabase)** |
| Client | **Kotlin Multiplatform from day one**, native UI per platform |
| Auth | **Google Sign-In + email fallback.** Contributors need no account at all |
| Media | **Cloudflare R2**, client-side compression before upload |
| Web | **SvelteKit**, SSR, edge-hosted |
| Payments | **None.** The product is free — payments removed by the owner's decision, 2026-09-11 |
| Encryption | Envelope encryption per vault, keys in KMS |

### 2.1 Why Postgres over Firebase

Firebase would be faster to v1 and its offline persistence would solve C1 for free. It loses on
three counts that matter more:

- The object model in `FEATURES.md` §3 is genuinely relational — `Relationship`→permissions,
  `Consent` per item, `SurfacingRule` filters. Firestore fights all of it.
- **Stage 3 needs data portability.** A clinician channel and an evidence study both require
  clean export and real queries. Firestore makes that painful.
- No lock-in. Supabase is open source and self-hostable if it ever needs to be.

The cost is building the sync layer, which C1 already established is the easy part here.

---

## 3. Both markets, without building for both twice

Dual-market is a product decision, not a billing one. Serving India and the rest of the world
from one codebase costs exactly two things, both in §3.1: **i18n from day one** and **a primary
database in Mumbai**. There is no per-geography pricing, no currency in the data model, and no
provider adapter. *(Payments were removed entirely by the owner's decision on 2026-09-11.)*

### 3.1 Consequences of dual-market that are easy to miss

- **Primary database in Mumbai (ap-south-1).** India is the higher-volume, more
  latency-sensitive and more cost-sensitive market; global users will not notice ~200ms extra on
  a form submit. The contributor web app is edge-rendered globally regardless, so the only
  round-trip to Mumbai is the write itself.
- **i18n from day one**, in both web and app. Not a Stage 2 retrofit. The prompt anchors
  (`STRATEGY.md` §4.1) need proper translation, not machine translation — they are the most
  carefully-worded text in the product.
- **Contributors will write in Hindi, Punjabi, Tamil.** Unicode throughout, font fallbacks
  tested on cheap devices, and no assumptions about text direction or length in layouts.
- **Reveals schedule in the recipient's timezone.** Store a timezone per person. A birthday
  reveal that fires on the wrong day is an unrecoverable failure.
- **Moderation gets harder across languages.** Organizer moderation (`FEATURES.md` §4.6) carries
  more weight because automated help is weaker outside English.

---

## 4. Kotlin Multiplatform, without the day-one tax

KMP is the right long-term call — the data layer is exactly what KMP is good at, and iPhone
recipients are coming whether or not v1 serves them. The friction is real though, so:

**Build the shared module from day one. Do not create the iOS target until Stage 2.**

Android consumes the shared module immediately, which enforces the discipline and keeps the
boundary honest. You pay no Xcode or CI cost until you actually want iOS.

```
shared/  (KMP)                          androidApp/
  model            FEATURES.md §3         Compose UI
  sync engine                             Glance widget (Stage 2)
  SQLDelight       local vault            WorkManager sync driver
  Ktor client                             Credential Manager auth
  crypto                                iosApp/  (Stage 2)
  surfacing rules                         SwiftUI
```

- **SQLDelight over Room** — the mature KMP choice, and the schema is hand-written anyway.
- **Native UI per platform.** Compose Multiplatform on iOS is still not where it needs to be for
  a product whose entire value is emotional polish.
- **The surfacing rules engine belongs in `shared`.** It is pure logic, it is the layer that
  carries the product to Stage 3 (`FEATURES.md` §2, P2), and it must behave identically on every
  platform.
- iPhone recipients in v1 get the read-only web vault. Adequate, not good.

---

## 5. How the pieces fit

```
Contributor (web, no account)
  SvelteKit SSR at the edge · signed collection token · drafts to localStorage
  resumable uploads · client-side image compression
        │
        ▼
Supabase Postgres (Mumbai) ── RLS for tenant isolation
  Person · Vault · Item · Consent · Relationship · Collection · SurfacingRule
        │                             │
        ▼                             ▼
  scheduled_jobs table          Cloudflare R2
  polled by a cron worker       encrypted blobs, signed short-TTL URLs
  reveals · nudges · birthdays  never public
        │
        ▼
Android (Kotlin/Compose + shared KMP)
  SQLDelight = read source of truth · WorkManager delta sync
  media prefetch by recency and favourites · FCM for reveals and nudges
```

**Scheduler:** a `scheduled_jobs` table polled every minute. Boring, debuggable, no new infra —
and the alternative (a hosted queue) buys nothing at this volume.

**Sync:** cursor-based delta on `(updated_at, id)`. Metadata syncs first; blobs prefetch in the
background.

### 5.1 The cursor stamp must be commit-ordered

**`updated_at = now()` is a correctness bug, not a style choice.** `now()` is transaction-*start*
time, and transactions commit out of order. Transaction A stamps `10:00:00.100` and commits at
`.400`; B stamps `.200` and commits at `.300`. A client pulling at `.350` receives B, advances
its cursor past A, and **never sees A again.**

That is a message lost permanently — the worst failure this product has, and it is silent.

**Fix:** allocate the stamp under the vault row lock, which is held until commit:

```sql
update vault set change_clock = greatest(clock_timestamp(),
                                         change_clock + interval '1 microsecond')
 where id = p_vault_id returning change_clock;
```

`updated_at` is then both a real timestamp and strictly commit-ordered per vault. Writes to one
vault serialise, which costs nothing here — a collection is 5–40 people over two weeks, and the
owner is the sole writer of their own content.

### 5.2 Archive and hide are NOT tombstones

Archive and hide are **state changes on a live row.** An archived item still exists, is still
readable, still exportable, still printable. Tombstoning it makes every client *delete* a message
the owner only wanted out of rotation — destroying exactly what the product promises to keep.

The real failure — a hidden item reappearing on another device — has three causes, and tombstones
fix none of them:

1. **A filtered pull stream.** If the server pulls `WHERE visibility = 'normal'`, hiding an item
   makes it drop *out* of the delta, so a device that never saw the change never learns.
   → **The sync stream must never filter on any mutable predicate.** Tombstones, hidden and
   archived rows all flow. Filtering happens only in the client's read queries.
2. **Whole-row last-writer-wins on push.** A device offline for a week pushes the whole row with
   `visibility='normal'` and reverts the hide server-side.
   → **Push field-deltas, never whole rows.** Field-level merge is the structural defence.
3. **Cursor skew** — §5.1.

Tombstones remain necessary for *real* removal: a blocked contributor's items, a rejected
message, an owner's own deletion, legal erasure. A tombstone carries no content — only
`(id, vault_id, deleted_at, updated_at, reason)`.

---

## 6. Security and privacy

- **Envelope encryption** — per-vault data key, wrapped by a KMS key. Item bodies and media
  encrypted at rest with it. Stepping stone to true E2EE at Stage 3 (`STRATEGY.md` §6).
- **Be honest in the policy.** With KMS-held keys the claim is *"we don't read your messages,"*
  not *"we can't."* Only E2EE buys the second sentence. Do not let marketing write it early.
- **Postgres RLS** for tenant isolation, enforced at the database, not in application code.
- **Signed short-TTL media URLs.** No public buckets, ever.
- **Rate limiting on open collection links** — "write anything to this person" is an abuse vector.
- **Contributor links carry an opaque secret, not a JWT.** Only its hash is stored; it is
  exchanged server-side for a short-lived scoped token. A JWT is bound to a signing secret that
  must be rotatable after any incident — and rotating it would dead-link every collection in
  every WhatsApp thread at once, breaking §7.2's promise that old links resolve forever. Opaque
  tokens also give per-link revocation and a rate-limiting hook.
- **No message content in logs. Ever.** Scrub at the logger, from the first commit. Impossible to
  retrofit, because by then the leaks are already written to disk.
- **Notification content stays off the lock screen** unless explicitly opted in. A widget showing
  a late parent's words is either the best thing in the app or a public exposure of grief on a
  train — and the difference is entirely whether the owner chose it.

### 6.1 A convergence worth noticing

Four requirements that look like they conflict actually reinforce each other:

> Offline-first (C1) means the whole vault is already decrypted on-device. So **search runs
> locally** — which means encrypting bodies at rest costs nothing in functionality, and the
> no-content-analytics promise (`IDEA.md` §6.3) becomes free rather than expensive.

Similarly, Stage 2 **themes need no content analysis at all**: every item stores `prompt_id`, so
*"times they showed up"* is a `GROUP BY` over the anchor the writer chose. That field keeps
paying for itself.

### 6.2 Where that convergence does NOT hold

The claim above is right about the Android app and incomplete everywhere else. Three corrections:

- **The web vault has no local corpus.** It is the v1 mitigation for iPhone recipients (§4), and
  it has no local database, so "search runs locally" simply does not apply to it.
  **Decision for v1: no search on the web vault.** The alternative — decrypting the whole vault
  into the browser tab — is practical at this size but changes what the privacy policy must say.
- **Four server-side flows still need an audited decrypt**: organizer moderation, export,
  abuse-report review, and — added 2026-09-11 — the **consented cross-vault join** at claim
  (`FEATURES.md` §3.2, Door B). All four are required, so this is a cost to accept, not avoid.
  Ordering is unaffected — every sort in the product is over plaintext timestamp columns.

  The join is the only one of the four that also **writes** ciphertext, and it is worth saying
  why it cannot avoid the decrypt. The item envelope's AAD binds `(vault_id, item_id,
  key_version)` (`worker/src/crypto/envelope.ts`), which is what makes a ciphertext copied into
  another vault's row fail its tag check instead of opening. So moving an item between vaults is
  necessarily *open under the source context, re-seal under the destination context* — the same
  shape as a DEK rotation (`worker/src/crypto/rotation.ts`), with the vault id changing too. An
  `UPDATE item SET vault_id` would leave every moved body permanently unreadable and would not
  fail until a person tapped the card. Both halves are audited (`app.key_access_audit`), and the
  destination `key_version` goes into the manifest that `RUNBOOK.md` §5.6 reverses from.
- **Do not add deterministic encryption or blind indexes** to recover server-side search. Both
  leak equality and frequency, and against short emotionally-templated messages — "thank you",
  a recipient's name — frequency analysis works well.

### 6.3 The on-device copy is the one that gets stolen

§6.1 says approvingly that the whole vault is decrypted on-device, and then never protects it.

Server-side envelope encryption defends a stolen database snapshot. It does **nothing** for the
plaintext SQLite file that is the read source of truth — on a phone that gets lost, rooted,
backed up over ADB, or handed over at a border. That is the copy an attacker actually reaches.

**SQLDelight runs on SQLCipher, with the key in the Android Keystore** (StrongBox where
available; `setUserAuthenticationRequired` off, so the widget can still read), and the widget
process sits inside the same trust boundary. Without this, "encrypted at rest" is true of the
copy nobody attacks and false of the one they do.

**This also silently fixes a second, unrelated problem.** The local schema uses `INSERT … ON
CONFLICT … DO UPDATE` in fourteen places across the sync apply path. UPSERT requires SQLite
3.24, and Android's *platform* SQLite is 3.18 at API 26, 3.22 at API 28, and only reaches 3.28
at API 29 — so on `minSdk 26` the entire sync write path would throw a syntax error at runtime
on Android 8.0, 8.1 and 9. Nothing on a developer machine catches it; it is device-only.

SQLCipher compiles its own SQLite into the app, so the platform version stops mattering. The
same bundled build removes the mirror-image trap on iOS, whose OS SQLite also lags.

**So SQLCipher is load-bearing twice over, and dropping it is not a security-only decision** —
it would also force `minSdk` to 29 or a rewrite of all fourteen upserts.

---

## 7. Scale

Rough, assuming ~11MB per mature vault (50 messages, 20 compressed photos, 10 voice notes).

| Vaults | Media | R2/month | Postgres |
| --- | --- | --- | --- |
| 100k | ~1.1 TB | ~$17 | fits a $25 plan |
| 1M | ~11 TB | ~$170 | modest |

Compute is negligible at any plausible size. **This product is cheap to run, indefinitely.**

**What actually breaks at scale is not infrastructure:**

1. **Abuse moderation** — human review, across languages.
2. **Support** — and it is the worst kind. Someone locked out of a vault containing messages from
   a person who has died is not a normal ticket. Account recovery deserves real design attention,
   well before it is needed.

Budget attention there, not on servers.

### 7.0 Cost of the free pilot

A closed pilot of 12–50 people runs at **$0/month**. The only fixed cost is a domain (~$12/yr),
which is required anyway for the Play privacy-policy URL.

| Component | Pilot tier | Cost |
| --- | --- | --- |
| Supabase (Postgres + Auth) | Free — 500MB DB, 50k MAU | $0 |
| Cloudflare R2 | Free — 10GB, egress always free | $0 |
| Cloudflare Pages / Workers | Free — 100k req/day | $0 |
| FCM | Free, unlimited | $0 |
| Resend (email) | Free — 3,000/month | $0 |
| Sentry / Crashlytics | Free tiers | $0 |

Pilot volume is trivial — roughly 300MB media and ~5MB database for 30 collections plus
self-seeded content. That is 3% of R2's free allowance. Note that media never touches Supabase
Storage, so its 1GB file limit does not apply.

**Three free-tier gotchas:**

1. **Supabase free projects pause after 7 days of inactivity.** A 12-tester/14-day closed test
   will have quiet days, and a paused project means a tester hits an error. Keep a cron ping
   alive, or go Pro.
2. **Supabase's built-in SMTP is rate-limited to a few emails per hour** — unusable even at pilot
   scale. Wire in Resend from the start; magic links and reveal notifications both need it.
3. **No automated backups on free.** Unacceptable for a product promising durability (C3).
   Free fix: **nightly `pg_dump` plus an R2 media sync into a separate bucket.** Costs nothing,
   and it is most of the export feature already owed to users (`FEATURES.md` §4.3).

**Thresholds:** R2 free covers ~900–1,000 vaults. Supabase's 500MB is a very large amount of
text — the pausing and backup concerns arrive long before any limit does. **First real line item
is Supabase Pro at $25/month**, worth taking as soon as strangers' vaults are on it rather than
waiting to be forced.

$0 pilot → ~$25/month through the first thousand vaults → the §7 table above from there.

Cost should not influence any pilot decision. The binding constraints are the Play testing rule
and available time.

### 7.1 The highest-consequence component

**The reveal scheduler.** A missed or mistimed reveal is a ruined birthday and an unrecoverable
first impression — for the organizer who booked it, the contributors who wrote, and the recipient.
Monitor it specifically, alert on it separately from everything else, and make it idempotent and
replayable. It deserves more test coverage than any other part of the system.

Four rules that follow, none of which are optional:

1. **Every job is a state transition guarded by a `WHERE` clause, not an action.** If the
   transition already happened, the job succeeds having done nothing. Idempotency comes from the
   guard, not from the worker being careful.
2. **Reveal intent is stored as `(local_date, local_time, timezone)`,** with the instant derived
   and recomputed nightly. Governments change DST rules with weeks of notice; an instant frozen
   months earlier then fires an hour off, and near midnight that is the wrong *day*.
3. **A late reveal must never fire silently.** `not_after` = the end of the recipient's local
   day. Arriving at 23:50 local is late but still a birthday; 00:10 the next day is the wrong
   day, and firing it is worse than holding it. Past `not_after` → `needs_attention` and page a
   human.
4. **Incomplete moderation must never block a reveal.** An organizer who stops three messages
   short the night before is the likeliest real-world failure. Reveal what is approved, notify
   the organizer about the remainder, and let the birthday happen.

**The heartbeat matters more than the error rate.** A dead worker produces a perfectly clean
error rate. Schedule a job every five minutes that must succeed — it is the only thing that
distinguishes "nothing went wrong" from "nothing ran."

---

## 7.2 Domains

Not yet purchased, and **not blocked on the product name.** The domain does four jobs:

1. **Privacy policy URL** — required by Play for every app since 2022-07-20. Baked into builds.
2. **Contributor links** — the primary surface. Every contributor meets the product as a URL
   pasted into a WhatsApp group. A `*.pages.dev` or `*.supabase.co` address reads as phishing,
   loses clicks, previews badly, and is sometimes filtered by corporate and ISP blocklists.
   **Do not use one, even in the pilot** — it would also invalidate any click-through learning.
3. **Email sending domain** — SPF/DKIM/DMARC, or magic links and reveal notifications land in
   spam. That is login and the central product moment, respectively.
4. **API and the read-only web vault** for iPhone recipients.

**Two classes of domain, two different rules:**

| Class | Examples | Rule |
| --- | --- | --- |
| Baked into builds | policy URL, API host | **Must never change.** So it must not depend on the product name, nor on Varcata (trademark classes 9/42 still unrun) |
| Shared in links | collection, reveal | May change later — links are generated server-side — but **every old link must resolve forever.** Permanent redirects; the old domain is never dropped |

A collection link sitting in a WhatsApp thread years later has to still work. Treat link
domains as permanent liabilities, not as branding.

**Plan:** buy one neutral domain now and use it for all four jobs through the pilot. When the
name is settled, buy the brand domain, move contributor links, and keep the first alive
permanently for redirects and the policy URL.

### 7.3 The package name is a deliberate placeholder

Everything is currently built under **`com.example.vault.*`**, which is not a mistake and not a
name anyone forgot to change.

`applicationId` is **irreversible after the first Play upload** and should derive from the
neutral domain in §7.2, which is not yet bought. Rather than pick something plausible that could
quietly become permanent, the code uses a prefix that **Play rejects outright** — so it cannot
ship by accident. A placeholder that fails loudly beats one that fails silently.

**Renaming is a single find-and-replace across the repo plus the `namespace` and
`applicationId` fields.** It is a gate before the first upload, not a refactor.

**Practical:** `.com`, or `.in` / `.app` as fallbacks. Avoid `.xyz`, `.link`, `.click` — worse
spam-filter reputation and more flagging in messaging apps, which is precisely the wrong tradeoff
for the two surfaces that cannot afford it. Buy at **Cloudflare Registrar** (wholesale, no
markup, ~$10/yr), which sits with the Pages/R2/Workers already in use.

## 8. Auth

- **Google Sign-In via Credential Manager** (the legacy Google Sign-In API is deprecated) with
  email magic-link fallback. Both are native to Supabase Auth.
- **Contributors never authenticate.** A signed collection token in the link, an anonymous
  submission, and only then the optional offer of their own vault. Any auth wall on the
  contributor flow breaks the growth loop outright.
- **Account recovery is a first-class feature**, for the reason in §7. Design it before launch.

---

## 9. Deliberately deferred

Video transcoding · dedicated search infrastructure · any ML · microservices · Kubernetes ·
custom CDN · realtime/websockets · GraphQL · an iOS target before Stage 2.

## 10. Build order

1. `shared` KMP module — model, SQLDelight schema, sync engine.
2. Supabase schema with RLS, and the `scheduled_jobs` worker.
3. Contributor web flow. **This is the surface that decides whether the product works**, so it
   gets built before the vault app, and it gets the most design time.
4. Android vault, offline read path first, sync second.
5. Moderation and reveal, end to end, with tests.

**Check the Play testing requirement now, not at launch.** Personal accounts created on or after
2023-11-13 need 12 testers for 14 days before production release, per app — unconfirmed for this
account. If it applies it is two weeks of calendar between "done" and "launched", and it is
better known now.
