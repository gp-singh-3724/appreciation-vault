# Appreciation Vault — Feature Map & Object Model

**Status:** Feature decisions made 2026-09-08. Read `STRATEGY.md` first for staging.
**Purpose:** Decide the full feature space once, so that v1 forecloses nothing.

> This is a **map, not a scope.** Everything here is decided in principle. Only §5 gets built
> first. The value of writing the rest down is that the object model in §3 can be designed
> against all of it, and nothing later becomes a migration.

---

## 1. The four decisions

| Decision | Chosen |
| --- | --- |
| Vault scope | **Wide from the start** — the vault holds others' appreciation *and* the owner's own content |
| AI in the writing flow | **None.** No AI touches human-authored message content, ever |
| Trusted circle | **Yes, opt-in, from Stage 2.** Model carries relationships-with-permissions from day one |
| Physical layer | **Print only, Stage 2.** A printed book. No hardware |

### 1.1 What "wide" does and does not change

**Changes:** the vault accepts the owner's own material — photos, notes to self, saved
screenshots of kind messages, milestones. This is a genuine hope box, not only an inbox.

**Does not change:** the **gift flow stays narrow.** What an organizer sets up and what a
contributor writes is purely appreciation-from-others. That is the acquisition engine and the
thing that is actually differentiated; it must stay sharp. Marketing describes the gift, not the
folder.

**The upside this unlocks:** a **second front door.** A person can start a vault alone, from
material they already have, with nobody gifting them anything.

```
Front door A — someone collects for you        → gift, viral, fills the vault deeply
Front door B — you seed it from what you have  → solo, instant, no social cost, never empty
```

B feeds A: a contributor shown their own vault can seed it in the same session instead of
bouncing off an empty screen. This strengthens the growth loop in `IDEA.md` §5 considerably.

*Corrected 2026-09-11:* until the two doors in §3.2, B fed A only on paper. A person who seeded a
vault of their own — or who organised one collection — could never afterwards *receive* one on
that account, because the claim refused an account that already held anything. Front door B cost
you front door A, permanently and silently. §3.2 is what makes this sentence true.

**The risk this creates:** a junk drawer, and self-authored content crowding out the words that
actually work. Two mechanisms, both non-negotiable and both in §3:

- `authored_by_owner` — a hard flag on every item.
- **Type-weighted surfacing** — others' appreciation always outranks the owner's own material in
  anything shown unprompted. The owner can browse their own content freely; it just does not get
  to be what appears on the home screen when they are low.

### 1.2 The AI boundary

**No AI in the writing flow.** No drafting, no polishing, no suggested phrasing. If a recipient
ever suspects a message was generated, the premise collapses retroactively across every message
in the vault — the asymmetry is brutal, so the conservative line is correct.

This leaves the blank-page problem, which is real. Solved without AI:

- Prompt anchors and the two-field scaffold (`STRATEGY.md` §4.1).
- **Worked examples drawn from the Stage 0 corpus** — real messages, anonymised, shown inline.
  This is a direct reason to run Stage 0 properly.
- **Voice, at Stage 2** — the best answer to "I can't write this." People who freeze at a text
  box can talk for ninety seconds.

*Boundary note:* mechanical transcription — OCR on a screenshot the owner imports from their own
phone — is not the writing flow and is treated as allowed. It never touches a message another
person authored. Flagging it explicitly because it sits near the line.

---

## 2. Extensibility principles

Three primitives. Everything in §4 is additive on top of them.

**P1 — The item is the atom, not the collection.** A birthday collection is one way an item comes
into existence. Items stand alone with their own provenance, so imports, direct messages, clinical
exercises and self-authored cards need no model change.

**P2 — Surfacing is a layer, not a feature.** A rules engine over *which item, to whom, when,
through what channel*. "Mental health mode" is then a surfacing policy, not a new app. **This is
the mechanism by which the product reaches Stage 3 without being rebuilt.**

**P3 — Consent and relationship state ride on every item.** Surfaceable unprompted? Printable?
Is the author archived, blocked, deceased? Retrofitting this is brutal, and it is what makes
estrangement and bereavement survivable rather than cruel (`IDEA.md` §6.2).

---

## 3. Object model

Sketch, not a schema. The named fields are the load-bearing ones.

**Corrected 2026-09-08** after a design pass found ten errors in the first draft. The
corrections are marked and explained in §3.1 — several are the difference between a working
product and a silent data-loss bug.

**Corrected again 2026-09-11.** This section used to be read — by the text and by the code — as
*one collection makes one vault.* It does not. **A person has one vault; a collection lands in
it.** That is §3.2, and it is the single fundamental change the product study returned.

```
Person
  id, display_name
  timezone                    ← REQUIRED. Reveals fire in the recipient's local time
  locale
  may exist with no account — a contributor who never signed up is still a Person

Vault
  id, owner_person_id, surfacing_prefs   ← UNIQUE on owner_person_id. ONE per
                                            person, for life. Never one per
                                            collection (§3.2)
  change_clock                ← the monotonic stamp source (TECH.md §5.1)
  sync_epoch                  ← bump forces every client to full-resync
  purged_before               ← tombstones older than this are gone

Item                          ← the atom
  id, vault_id
  type            : appreciation | note | photo | saved_message | audio | video | milestone
  author_person_id
  authored_by_owner : bool    ← the single most important flag in the schema. STORED
  provenance      : collected | direct | imported | self
  body            : {what_happened, why_it_mattered}   ← STRUCTURED, inside the envelope
  body_lang                   ← en | hi | pa | ta …
  collection_id   : nullable  ← an item need NOT belong to a collection (P1)
  prompt_id       : NOT NULL  ← which anchor produced it; sentinels for self-authored items
  prompt_version
  created_at                  ← when it was written
  event_date      : nullable  ← when the remembered thing happened. Different, and it matters
  event_date_precision : day | month | year | unknown

  ── three separate states, three different actors ──
  visibility        : normal | archived | hidden   ← the OWNER decides
  moderation_state  : pending | approved | rejected | auto_held   ← the ORGANIZER decides
  revealed_at       : nullable                     ← the CLOCK decides

Consent            (on Item)  ← (P3)
  surfaceable_unprompted : bool
  printable              : bool
  author_revocable       : bool   ← needs a receipt token to mean anything (§3.1)

MediaObject                   ← a table, not an array on Item
  id, vault_id, r2_key, content_hash, byte_size, mime, dimensions
  state : pending | uploaded | missing | quarantined
  wrapped_object_key, key_version
  purge_after                 ← R2 grace period so in-flight signed URLs do not 404
ItemMedia
  item_id, media_id, ordinal

Relationship
  vault_id, person_id
  kind        : contributor | trusted            ← blocked is NOT a kind
  state       : active | archived | deceased | blocked
  permissions[]               ← empty in v1; the trusted circle fills this at Stage 2
  surfaceable_unprompted_default   ← per-person, for bereavement and estrangement

Collection
  id, organizer_person_id, recipient_person_id, recipient_vault_id
                              ↑ a POINTER to the recipient's one vault. The
                                collection lands there; it does not own it,
                                and creating one need not mint one (§3.2)
  occasion, deadline_at
  reveal_local_date, reveal_local_time, reveal_timezone   ← the INTENT
  reveal_at                   ← DERIVED from the above, recomputed nightly
  state : draft | collecting | moderating | scheduled | revealed | cancelled

CollectionLink
  collection_id, token_hash   ← the secret itself is never stored
  expires_at, revoked_at, max_submissions, submission_count

SurfacingRule
  vault_id, channel : widget | notification | in_app
  filter            : types[], people[], date_ranges[]
  weights           : by (authored_by_owner, type) — not by type alone (§3.1)
  quiet_hours
  blackout_dates    : recurrence-aware — annual | once | annual_window

SurfacingEvent
  what was shown, when, through which channel, and what the owner did next
  item_id only — never any message content, not even here
  client_event_id             ← written offline, so pushes must be replay-safe

ScheduledJob
  job_type, dedupe_key, run_at, not_after, state, attempts, payload (IDs only)
```

### 3.1 Details worth defending, and the ten corrections

**The three that were right the first time:**

- **`authored_by_owner` is not derivable** from `author_person_id == owner`. Imports and saved
  screenshots are authored by someone else but added by the owner. Store it explicitly.
- **`event_date` separate from `created_at`.** "A moment I still think about" has a *when*, and
  it is not the day it was typed. This powers anniversary-aware surfacing later.
- **`prompt_id` on every item.** Without it you can never tell which prompts produce messages
  that land, which is the highest-leverage thing you will ever learn about this product.

**What was wrong:**

- **`visibility` collapsed three actors into one enum.** Whether a message is *acceptable* is the
  organizer's call, whether the *moment has arrived* is the clock's, and whether the owner *wants
  to see it* is the owner's. One column means the reveal job writes the column the owner writes —
  so a stale offline device could un-hide a blocked ex's message, or fire a reveal early. Three
  columns. And moderation belongs on the **item**, because §4.6 moderates *every message*.
- **`prompt_id` was nullable here and required three paragraphs below.** `NOT NULL`, with
  sentinels (`self.photo`, `import.screenshot`, …). Nullable means the Stage-2 themes `GROUP BY`
  silently drops every self-authored item.
- **`blocked` appeared in both `kind` and `state`.** Two columns that can disagree about the most
  safety-critical fact in the model, and the drift is silent. Blocked is a state.
- **`weight_by_type` cannot express §1.1's own goal.** A friend's `note` and the owner's note to
  self are the same type and must not weigh the same. Weight over `(authored_by_owner, type)`.
- **`blackout_dates` as a flat list fails in year two.** A death anniversary is annual; a plain
  date list protects the first one and then fails on precisely the day the feature exists for.
- **`media_refs[]` cannot carry** a foreign key, upload state, byte size, content hash or key
  version — all of which the R2 flow needs. It is a table.
- **`body_text` as one field loses the two-field scaffold** that `PROMPTS.md` §2 forces and that
  the one-at-a-time reader and the printed book both need. Structured JSON inside the envelope.
- **`reveal_at` as an instant fires on the wrong local day** when tzdata changes. Store intent.
- **`Person` had no timezone**, which the reveal scheduler requires.
- **`author_revocable` had no mechanism.** A contributor has no account and no way back in, so
  the flag was decorative. It needs a receipt token issued at submit time.

### 3.2 A person has one vault; a collection lands in it

*Corrected 2026-09-11. The owner's decision is `review/DECISIONS-2026-09-11.md`; the eight-lens
study that found this is `review/STUDY-IMPROVEMENTS.md`.*

**The invariant, which was always in the schema.** `vault_owner_person_id_key`
(`0001_schema.sql:211`) is a UNIQUE index on `vault.owner_person_id`: **one vault per person, for
life.** There is no second vault and no mechanism for making one. `Collection.recipient_vault_id`
is therefore a *pointer* to the recipient's one vault, and `Item.collection_id` is nullable for
the same reason P1 gives — a collection is one way items come into existence, never the container
they live in.

**What contradicted it.** `public.create_collection` (`0005`) minted a fresh person *and* a fresh
vault on every call, unconditionally. Both statements can only be true if a person receives at
most one collection in their life. And because `app.adopt_person`'s emptiness scan reads every
single-column foreign key pointing at `person` or `vault` out of `pg_constraint` — which includes
`collection.organizer_person_id`, `item.author_person_id` and `relationship.person_id` — the wall
is hit in **month one, not year two**: organize one collection, or seed a vault of your own, and
you can never afterwards *receive* one on that account. The first cohort of friends collecting for
each other are precisely the people that locks out.

**The decision: both doors.** Each handles one case, and only one of them ever moves a row.

**Door A — target an existing recipient at creation. Zero rows move.** An organizer creating a
collection may point it at a person they have **already collected for**: the new collection
carries that person's existing `recipient_person_id` and `recipient_vault_id`, contributions land
straight in the vault that is already theirs, and there is no claim step and nothing to migrate.
This is the year-two birthday, and it is the whole of the same-organizer case.

> **Security scope, non-negotiable.** `0008` §4 deliberately closed the write-into-an-existing-
> vault door at creation time, and Door A must not reopen it. The candidate set is exactly *the
> people this organizer has collected for*, resolved server-side by
> `collection.organizer_person_id = the caller`. Never an arbitrary vault id in a request, never a
> lookup by name, address or phone, never a search box, never a list that grows by guessing an id.
> The scoping is sufficient precisely because it grants the organizer no reach they did not
> already have — they filled that vault once already. `person` is still not a directory.

**Door B — a consented join at claim. The only path that moves rows.** Today a claim by an
account that already holds a vault here raises `AV004 account_not_empty` and dead-ends in *"sign
in with an address you have not used here before"* — i.e. it tells a person to keep their life in
two accounts. Instead, the claimant is shown what is on offer — **how many messages and which
occasion, never a word of the messages** — and decides: *"These 14 messages were collected for
you. Add them to your vault?"* On yes, the collection joins the vault they already own. This
covers a different organizer each year, the self-seeder who later receives, and the organizer who
later receives.

Four rules ride on Door B. All four are load-bearing and none is a detail:

1. **Never automatic.** Everybody who already holds a vault here is an organizer or a
   self-seeder — which is to say, exactly the people standing in the WhatsApp group the link was
   pasted into. An automatic join would serve the *leaker*: it would spend the link, lock the real
   recipient out by `AV003`, and leave the repair as surgical extraction from a third party's
   intimate vault. Consent is what makes a wrong join visible in the moment; the manifest is what
   makes it survivable afterwards.
2. **One-shot stays one-shot.** "Claimed" means **ever adopted**, per the `recovery_event` audit
   trail — not "currently bound". `person.auth_user_id` is `ON DELETE SET NULL`, so a
   binding-only check lets a spent link claim again after an account deletion;
   `supabase/tests/06_vault_claim.sql` TEST 25 proves it. A join writes its audit row against the
   **link's** person row, so that check keeps biting after the join has moved everything
   elsewhere.
3. **Reversible, with a manifest.** The join writes collection, from-vault, to-vault and
   key_version to `recovery_event`; `item.collection_id` identifies every row it touched.
   `RUNBOOK.md` §5.6 is how it is read and undone. That undo is where *"nothing is lost"* is
   actually at stake.
4. **The identity that survives is the claimant's.** The join does not bind the claimant to the
   collection-minted person row; it moves the collection to the person row they already have, and
   releases the collection-minted person and its now-empty vault the way `app.adopt_person` does —
   detached, never deleted (`RUNBOOK.md` §6.4).

**Why the move cannot be an `UPDATE item SET vault_id`.** Bodies are sealed with the vault's DEK
and the AES-GCM AAD binds **(vault_id, item_id, key_version)** — `worker/src/crypto/envelope.ts`,
`envelopeAad()`. That binding is the point: it converts "copy a ciphertext into another vault's
row and read it under your own ACL" into a tag-check failure. So rewriting `vault_id` alone leaves
every moved body permanently unopenable, and nothing notices until the recipient taps the card.

The move is a **reseal**: open each body under the *source* context (source vault's DEK at the
item's `body_key_version`), re-seal under the *destination* context (destination vault's active
DEK, same item id, the destination's version), and write `body_sealed`, `body_key_version` and
`vault_id` in one transaction. It is the operation `worker/src/crypto/rotation.ts` already
performs for a DEK rotation — every row opened under its own AAD and re-sealed under its own AAD,
so the rotation cannot launder a row swap — with the vault id changing as well as the version.
What follows from that, and must not be discovered later:

- It is a **fourth privileged server-side decrypt path**. `TECH.md` §6.2 named three. It writes an
  `app.key_access_audit` row like the other three.
- The manifest records the **destination key_version**, because a DEK rotation may run between the
  join and the undo, and the undo has to know what it is reversing.
- Everything vault-scoped travels with the items: `item_media` and `media_object` (`vault_id`,
  plus `wrapped_object_key` / `key_version` once object keys are actually written — they are null
  today), one `relationship` row per author in the destination vault, and the `collection` row's
  own `recipient_person_id` and `recipient_vault_id`.
- Stamps and tombstones are not optional. `app.stamp()` allocates the destination vault's
  `updated_at` so the destination's sync cursor sees the arrival (`TECH.md` §5.1), and the source
  vault gets tombstones so any device that ever held those rows drops them. In Door B the source
  vault has no device — it is the collection-minted vault of a person who never signed in — but
  the undo reverses the direction, and then the destination *is* a live device.

**What neither door changes.** Organizer-led collection over two opaque hash-stored links. No
contacts, no friend list, no phone identity, no app-to-app send, no recipient-initiated flow, no
directory. Contributors never authenticate. Reveal links and vault tokens never expire, on
purpose. Surprise by default: nothing outbound names the recipient. And no counter, badge, streak,
dot or feed anywhere (`DESIGN.md` §13) — the join's "14 messages" is a sentence a person is
answering yes or no to, once, not a number displayed on a surface.

---

## 4. The full feature map

Each row is decided in principle. The stage column is when it gets built.

### 4.1 Capture — getting things into a vault

| Feature | Stage |
| --- | --- |
| Organizer-led collection for an occasion | 1 |
| Seed your own vault: photos, notes, milestones | 1 |
| Import saved screenshots of kind messages | 1 |
| Direct message into someone's existing vault | 2 |
| Standalone "write something for X" link, no collection | 2 |
| Annual re-collection on the same birthday — **the model half is Stage 1** (§3.2, Door A) | 1 / 2 |
| Bulk import from email or a chat export | 2 |
| QR code at a physical event — wedding, funeral, farewell | 2 |
| Clinician-issued setup link | 3 |

*On annual re-collection:* what Stage 1 ships is the **ability** for a second collection to land
in a vault that already exists — Door A when it is the same organizer, Door B when it is not
(§3.2). What waits for Stage 2 is the *prompting*: the organizer's annual reminder in §4.5. The
distinction matters because the model half was the part that could not be retrofitted, and it is
the part `STRATEGY.md` §3 calls the entire wedge.

### 4.2 Composition — quality of what gets written

| Feature | Stage |
| --- | --- |
| Prompt anchors, never a blank box | 1 |
| Two-field scaffold: what happened / why it mattered | 1 |
| Specificity nudge on very short or adjective-only submissions | 1 |
| Worked examples from the Stage 0 corpus | 1 |
| Photo attachment | 1 |
| Voice notes — the answer to the blank page, and the highest-value medium | 2 |
| Video | 2 |
| Handwriting scan — a letter, a card | 2 |
| Co-signed message from a couple or a family | 2 |
| Non-English composition and translation | 2 |
| AI drafting or polishing | **Never** |

### 4.3 The vault

| Feature | Stage |
| --- | --- |
| Timeline, per-person view, one-at-a-time reader | 1 |
| Per-contributor archive and hide | 1 |
| Full export, any time, no account needed to keep it | 1 |
| Search | 2 |
| Themes — "times I showed up", "things I'm good at" | 2 |
| Favourites: the ones that actually work on you | 2 |
| **Printed book** | 2 |
| Legacy and inheritance — what happens to a vault when its owner dies | 3 |
| Self-authored coping cards | 3 |

### 4.4 Surfacing — the moment of need

**The most important layer in the product.** Everything here is opt-in and user-configured.
No mood detection, no inference, at any stage.

| Feature | Stage |
| --- | --- |
| One at a time, never a scrolling wall | 1 |
| Crisis resources, quiet, always one tap away | 1 |
| Home-screen widget | 2 |
| "I need this right now" — serves one item, not a list | 2 |
| Scheduled nudge | 2 |
| Quiet hours and blackout dates | 2 |
| Anniversary-aware surfacing, opt-in per date | 2 |
| Watch complication | 3 |
| **Escalation ladder:** an item → a specific person's item → *call them* | 3 |
| Trusted person can send into the vault unprompted | 3 |

### 4.5 Growth

| Feature | Stage |
| --- | --- |
| Contributor is shown their own vault — and can seed it immediately | 1 |
| Organizer annual reminder | 2 |
| Reciprocity prompt: "X wrote for you — write for someone?" | 2 |
| Shared occasions calendar | 2 |
| Therapist referral channel | 3 |

*Unblocked 2026-09-11:* the reciprocity prompt and the annual reminder both end in "…so collect
for them", and both used to walk the person they served into a vault they could never receive
into (§3.2). They are still Stage 2 features; they are no longer features that would have made
the product worse when they shipped.

### 4.6 Trust and safety — not futuristic, required

A "write anything to this person" link is an abuse vector. This is not optional work.

| Feature | Stage |
| --- | --- |
| **Organizer moderates every message before reveal** | 1 |
| Recipient can block a contributor and remove their items | 1 |
| Report | 1 |
| Rate limiting and abuse detection on open collection links | 2 |
| Deceased-contributor handling — never surprise, always opt-in | 2 |
| Impersonation handling | 2 |
| Coercion: an abuser filling someone's vault | 2 |
| Minors | 2 |
| Duty-of-care review before any Stage 3 feature ships | 3 |

#### Open question: what does *block* mean when one human is several person rows?

**This is not decided. The decision brief is `review/BLOCK-IDENTITY-2026-09-11.md`; the owner has
to pick.** It is written here because the one safety control `IDEA.md` §6.2 demands has a hole in
it, and a hole in a safety control that is not written down is a hole nobody remembers.

**The current behaviour, exactly.** `public.block_contributor(vault_id, person_id,
remove_items)` sets `relationship.state = 'blocked'` for **that one `person_id`** and removes
items whose `author_person_id` is **that one `person_id`**. Nothing links two person rows that are
the same human, because nothing in this product knows two person rows are the same human:
`person` carries `display_name`, `timezone` and `locale`, and a contributor has no account, no
address and no phone by design (`TECH.md` §8). So:

- `submit_contribution` inserts a **fresh person row per submission**, so one aunt writing twice
  in one collection is already two rows and a block on one leaves the other's message in place.
  The hole predates §3.2 — it is not created by the join.
- §3.2 widens it. Once collections from different organizers land in one vault, the same human can
  appear once per collection, and a block set on this year's row does not hold for last year's.

**Two facts that constrain every option.** A block that removes items calls `app.remove_item`,
which **deletes the row** and leaves a contentless tombstone — the words are gone, recoverable
only from a backup. And nothing can un-block: `blocked_at` is not in the `authenticated` UPDATE
grant while `relationship_blocked_at_shape` requires it whenever `state = 'blocked'`, so moving a
relationship back to `active` is a `service_role` operation. A block is therefore the least
reversible thing a recipient can do in this product, which is exactly why the fan-out question
cannot be answered by guessing.

Until it is decided, say nothing in any UI that implies a block covers a person rather than a
message's author row.

### 4.7 Trusted circle — Stage 2, opt-in

Model support from day one via `Relationship.permissions`; no UI until Stage 2.

- Owner nominates a small number of people.
- They may send into the vault any time, without an occasion.
- They are the *"call them"* step at the end of the escalation ladder.
- **They never see vault contents.** Being trusted is a permission to give, not to read.
- Fully revocable, silently, with no notification to the removed person.

**Explicitly rejected:** notifying the circle that the owner is struggling. It is
surveillance-adjacent, it requires the mood inference this product refuses to do, and it is the
fastest route into the regulated category the whole strategy is built to avoid.

---

## 5. What this changes about v1

Against `STRATEGY.md` §4, the wide-vault decision adds exactly this and nothing more:

- **Add your own item** — photo, note, milestone, or a saved screenshot. Four types, one flow.
- `authored_by_owner` and type-weighted surfacing wired in from the first commit.
- The contributor's own vault is **seedable on the spot**, not an empty room.

Still not in v1: voice, video, widget, search, themes, print, trusted circle, direct messages,
bulk import, and anything resembling a feed.

**iOS was removed from that list on 2026-09-13** and is now a native app — `STRATEGY.md` §4
and `GLOBAL.md`. It is the one item here that was holding back the person the product is for
rather than a feature the product could do without.

---

## 6. Consequence for Stage 0

Two additions to the manual validation in `STRATEGY.md` §2, both cheap:

1. **Keep every message, tagged with the prompt that produced it.** The corpus is what the worked
   examples in §4.2 are made from, and prompt-level results are the most valuable output of the
   whole exercise.
2. **Ask each recipient what they already have** — the screenshots folder, the saved chat, the
   box of cards. That sizes front door B before you build it.
