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

**Does not change:** the **gift flow stays narrow.** What an organizer buys and what a
contributor writes is purely appreciation-from-others. That is the acquisition engine and the
thing that is actually differentiated; it must stay sharp. Marketing describes the gift, not the
folder.

**The upside this unlocks:** a **second front door.** A person can start a vault alone, from
material they already have, with nobody gifting them anything.

```
Front door A — someone collects for you        → gift, viral, paid, fills the vault deeply
Front door B — you seed it from what you have  → free, instant, no social cost, never empty
```

B feeds A: a contributor shown their own vault can seed it in the same session instead of
bouncing off an empty screen. This strengthens the growth loop in `IDEA.md` §5 considerably.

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

```
Person
  id, display_name
  timezone                    ← REQUIRED. Reveals fire in the recipient's local time
  locale
  may exist with no account — a contributor who never signed up is still a Person

Vault
  id, owner_person_id, surfacing_prefs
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
  occasion, deadline_at
  reveal_local_date, reveal_local_time, reveal_timezone   ← the INTENT
  reveal_at                   ← DERIVED from the above, recomputed nightly
  state : draft | collecting | moderating | scheduled | revealed | cancelled
  paid, currency, payment_provider, payment_ref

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
| Annual re-collection on the same birthday | 2 |
| Bulk import from email or a chat export | 2 |
| QR code at a physical event — wedding, funeral, farewell | 2 |
| Clinician-issued setup link | 3 |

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
bulk import, iOS, and anything resembling a feed.

---

## 6. Consequence for Stage 0

Two additions to the manual validation in `STRATEGY.md` §2, both cheap:

1. **Keep every message, tagged with the prompt that produced it.** The corpus is what the worked
   examples in §4.2 are made from, and prompt-level results are the most valuable output of the
   whole exercise.
2. **Ask each recipient what they already have** — the screenshots folder, the saved chat, the
   box of cards. That sizes front door B before you build it.
