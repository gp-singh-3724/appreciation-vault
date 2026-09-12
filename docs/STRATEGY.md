# Appreciation Vault — Strategy & Staging

**Status:** Decisions made. Supersedes the open questions in `IDEA.md` §9.
**Companion:** `FEATURES.md` — feature map and object model. `TECH.md` — stack and architecture.
`DESIGN.md` — design system. `PROMPTS.md` — the five prompt anchors, written in full.
**Date:** 2026-09-08
**Owner:** Gurpreet Singh

---

## 1. The refinement

The question was: *can the final goal be a mental health product, if we start with the
keepsake?*

**Yes — and the way to get there is not by repositioning the app later.**

This is the central idea of this document, so it is worth stating precisely:

> A hope box is a hope box regardless of the label on the box. The therapeutic function is
> present in v1 whether or not anyone calls it therapeutic. What separates "a gift app" from
> "a mental health product" is **not the app** — it is the evidence behind it and the channel
> it reaches people through.

So the plan is not `keepsake app → rebrand → mental health app`. That path is the one that
usually kills products: the install base joined for gifting, the new framing alienates them,
and you inherit store scrutiny you spent two years avoiding.

The plan is:

```
same product, all the way through
    ↓
what accumulates around it changes
    ↓
  Stage 1: the gift               → people use it
  Stage 2: the vault gets used    → the reaching-out layer proves retention
  Stage 3: evidence + clinicians  → it is a mental health product, in the only
                                    sense that matters, without ever being
                                    listed as one
```

The public framing stays **gift and keepsake**, permanently. §4 of `IDEA.md` stands.

---

## 2. The ladder

Each stage is independently worth shipping. Each one has an explicit gate — the thing that
must be true before climbing. If a gate fails, you stop at a stage that is still a real
product.

### Stage 0 — Prove it by hand (no code)

Run **20–30 real collections manually.** A form, a spreadsheet, and a hand-built page or PDF
delivered to the recipient. Real birthdays, real people, mostly people you know.

The **gate** is three things and nothing else:

| Question | What a pass looks like |
| --- | --- |
| Will contributors actually write? | >60% of people asked submit something |
| Do the prompts force specificity? | Most messages contain a concrete event, not adjectives |
| Does the reveal land? | Recipients react strongly and unprompted; some ask to do one |

**Cost:** a few weekends. **Value:** you get a real corpus of messages to design against, which
is the single thing you cannot get any other way. Do not skip this. The empty-box failure mode
in `IDEA.md` §7 is precisely the thing this stage catches before it costs you six months.

**Gate to Stage 1:** contributors write, and the messages are specific.

#### Also ask these, because only Stage 0 can answer them

None of the seven below is a gate. They are the questions that are **free to ask while you are
standing in the middle of 20–30 real collections and impossible to recover afterwards** — once
code is doing the asking, each one becomes a guess that some shipped behaviour is already
defending. Ask them in the same conversation that thanks people, write the answers in the same
spreadsheet as the corpus, and record the refusals and the silences too: a "no" here is the
cheapest information in the entire project.

1. **"Would you put this on your home screen — and who else sees your home screen?"** The Stage 2
   gate is "people open the vault on ordinary days", and a failed gate there is ambiguous: it can
   mean the ambient layer is unwanted, or only that it does not exist yet. This question
   distinguishes the two before a widget is built, and the second half is the answer that matters
   in a house where one phone is passed around — the words are a private thing arriving on a
   surface other people look at.
2. **How many contributors needed someone else to write for them — who wrote it, and in what
   language?** One niece typing for a grandmother, in whichever of their two languages the
   *typist* found easier, is a different product from one person writing for themselves. This
   sizes the scribe question and the voice question without building either, and it is invisible
   from the corpus: a scribed message looks like any other row.
3. **Refusal-to-type rate, and spoken-versus-typed specificity.** Count the people who agree and
   then write nothing. Accept WhatsApp voice notes out of band, transcribe them by hand, and
   code them for concrete events against the typed ones. If spoken contributions come back *more*
   specific, or if offering dictation does not rescue a high refusal rate, voice is not a Stage 2
   nicety — it is fundamental, and the item model already carries media for exactly that reason.
4. **"What do you already keep?"** The screenshots folder, the saved chat, the starred WhatsApp
   messages, the box of cards in a cupboard. `FEATURES.md` §6 says this is what sizes front door B
   — keeping a vault of your own with nobody organising anything — before a line of it is built.
5. **Does any contributor object to the organizer reading what they wrote, or ask for their name
   not to be shown?** Observable only once the organizer can actually see names, which is one more
   reason blind moderation was the wrong shape. Even one occurrence changes what the contributor
   page must say *before* someone starts writing.
6. **Did the organizer remember the morning?** In Stage 0 you are the scheduler, so this is the
   only time it can be measured at all. Per collection, record whether the organizer needed a
   nudge, how late the hand-off was, and what their own clock said when it was due — 09:00 in the
   recipient's timezone is routinely 03:30 where the organizer is. That number decides how much
   reminding v1 owes them, and it is unmeasurable the moment software starts doing the reminding.
7. **Does a message nobody asked for read as a gift or an intrusion?** With consent, hand one
   person one message on an ordinary day — chosen by you, not by them, with no occasion attached —
   and ask afterwards how it landed. Nothing here detects anything and nothing is inferred from
   their answer (§3 decision 9 is not negotiable); the question is only whether an *unchosen*
   message is welcome, and that single answer is what the ambient layer of Stage 2 stands or falls
   on. It costs one message to ask now and a shipped feature to ask later.

### Stage 1 — The gift product

Organizer-led birthday collections. Web contributor form, Android vault app, free.
Scoped in §4 below.

**Gate to Stage 2:** organizers repeat (a person who ran one collection runs another), and
contributors open their own empty vault at a measurable rate. That second number is the viral
loop; if it is near zero the loop is imaginary and growth has to be bought.

*Note on measuring the first number, added 2026-09-11:* a repeat collection is now either a new
recipient or the **same** recipient a year on (§3, Door A). Count both, and keep them apart — an
organizer who collects for the same person twice is evidence for recurrence, which is the wedge;
an organizer who collects for two different people is evidence for the loop. They are different
claims and one number hides which of them happened.

### Stage 2 — The vault becomes something you keep

This is where therapeutic value actually lands, and it is where most of the hard design is.

- **Home-screen widget** — one message, rotating, user controls the rotation.
- **Voice notes** — the highest-value medium in the whole product. Held back from v1 only for
  scope, not because it is optional.
- **Per-contributor controls** — archive, hide, "never surface unprompted." (`IDEA.md` §6.2)
- **Messages outside occasions** — someone can add to your vault any day, not just birthdays.
- **Annual re-collection** — the birthday comes round again. This is what makes the vault
  *grow*, and it is the entire difference between this and Kudoboard. *Amended 2026-09-11: the
  model half of this is Stage 1, not Stage 2. A second collection can land in a vault that
  already exists as of the two doors in §3 and `FEATURES.md` §3.2; what is still Stage 2 is the
  reminding — the organizer's annual prompt. The order matters, because the model half was the
  only part that could not be retrofitted.*

**Gate to Stage 3:** people open the vault on ordinary days, not just at the reveal. If the only
opens are the reveal, you have built a nicer greeting card and should be honest about that.

### Stage 3 — The mental health product

Not a new app. Three additions:

1. **An opt-in "keep this close" mode** inside the existing app — the deliberate hope-box
   configuration, with crisis resources surfaced properly. Opt-in, never in the store listing,
   never in onboarding.
2. **Evidence.** A small pre/post study, ideally with an academic or clinical collaborator. The
   Virtual Hope Box RCT (Bush et al., 2017) is the template and the comparison point. This is
   what converts "nice app" into something a clinician can recommend without risk.
3. **A clinician channel.** Therapists already recommend hope boxes and already tell patients to
   build them out of shoeboxes and screenshots. Handing them a good tool is a real distribution
   path, and it is B2B2C — it does not require you to market a mental health app to consumers,
   or to enter that store category at all.

**This is the answer to "can the final goal be mental health": yes, via evidence and clinicians,
not via the App Store category.**

---

## 3. Decisions

The nine open questions from `IDEA.md` §9, decided.

| # | Question | Decision |
| --- | --- | --- |
| 1 | Product name | Undecided — direction in §7 |
| 2 | Platform / stack | Web contributor flow + Android vault app. §5 |
| 3 | v1 wedge occasion | **Birthday** |
| 4 | Solo vs. group collect | **Group, organizer-led** (solo message also possible, free) |
| 5 | Free / paid boundary | **Everything is free** — contributing, the vault, and booking the reveal. Payments removed by the owner's decision, 2026-09-11 |
| 6 | Local-first vs. E2EE cloud | **Encrypted cloud with recovery**, not E2EE in v1 — see §6 |
| 7 | Media types v1 | Collections: **text + one photo.** Owner may also add own photo/note/milestone — see `FEATURES.md` §1.1. Voice in Stage 2 |
| 8 | Surprise or known | **Surprise by default**, organizer can disable |
| 9 | Moment-of-need trigger | **User-configured only** — widget + optional scheduled nudge. No detection, ever |

### Why birthday

Farewells produce more naturally specific messages, and hard times have the highest therapeutic
fit. Birthday still wins, on three grounds:

- **Frequency and predictability.** Everyone has one, it is on a calendar, it recurs annually.
  The whole game is filling vaults, and this is the only occasion that fills the same vault
  again next year.
- **Lowest social cost.** Nobody has to explain why they are collecting messages.
- **It recurs, so the vault grows.** Farewell is once per relationship. Kudoboard owns the
  workplace-farewell market and it is a one-off artifact business. Recurrence is the wedge that
  makes this a different product rather than a worse-funded competitor.

The cost of choosing birthday is that birthday praise drifts generic — "happy birthday, you're
the best!" — which is exactly the praise that fails `IDEA.md` §3, Problem 3. **That cost is paid
entirely in the prompt design** (§4.1). If the prompts work, birthday is the best wedge. If they
do not, no occasion saves you.

### How the recurrence actually works — decided 2026-09-11

The three grounds above all rest on one sentence: *the same vault fills again next year.* Until
2026-09-11 the code could not do it. `create_collection` minted a fresh person and a fresh vault
on every call, and the claim refused any account that already held anything — so organizing one
collection, or seeding a vault of your own, permanently disqualified you from ever receiving one.
Year two told the recipient, verbatim, to sign in with an address they had not used here before.
Recurrence was not a Stage 2 feature waiting to be built; it was foreclosed. The 8-lens product
study of 2026-09-11 found it, and the owner's decision (`review/DECISIONS-2026-09-11.md`) is
**both doors**. The object model and the security scoping are `FEATURES.md` §3.2.

Which door serves which case:

| The case | Door | What happens |
| --- | --- | --- |
| Same organizer, next year's birthday — the wedge in its pure form | **A** | The organizer points the new collection at someone they have already collected for. Contributions land in the vault that is already theirs. No claim, no rows moved, nothing to undo |
| Same organizer, a different occasion for the same person | **A** | Identical. `collection.occasion` changes; the vault does not |
| A different organizer this year — a sibling takes a turn, or a friend | **B** | The recipient claims with the account they already have, and is asked whether to add the new collection to their vault. Consented, logged, reversible |
| The self-seeder (front door B) who is later collected for | **B** | Same. Seeding a vault of your own no longer costs you the ability to receive one |
| The organizer who is later collected for — the first cohort, collecting for each other | **B** | Same. This is the common case in Stage 0 and Stage 1, not an edge |
| A recipient who has never signed in at all, second collection | **A**, if that organizer ran the first one | Otherwise it is the ordinary unclaimed flow, and the two collections land in two vaults until whoever claims joins them |

Door A is the cheap correct answer and it moves nothing. Door B is the only path that moves rows,
so every safeguard concentrates there: never automatic, consented in words, a manifest in
`recovery_event`, and an undo (`RUNBOOK.md` §5.6). The keepsake promise is *nothing is lost*, and
a cross-vault move is the one operation in the product that could break it — which is why it is
the one operation with a written reversal.

**What this does not license.** No contact list, no directory, no lookup and no search: Door A's
candidate set is the organizer's own prior recipients and nothing wider. The link shape, the
never-expiring links, surprise-by-default and the absence of any counter or feed are all
unchanged. Recurrence is a property of the object model, not a new surface.

### Why organizer-led

This is the quiet fix for the hardest problem in the whole idea. `IDEA.md` §3 Problem 1: asking
for appreciation about yourself is socially expensive, and the people who need it most will not
do it.

**So they never do it.** Someone else does the asking, on their behalf, for their birthday —
which is a thing people already do, and already feel good about doing. The recipient is not
involved in the ask at all. The acquisition problem stops being a psychological problem and
becomes a normal organizing problem.

### Why the product is free

**Decided by the owner, 2026-09-11: the product is free. No payments, ever, in this codebase.**
This overrules the earlier recommendation that the organizer pays once per collection; that
section was replaced on 2026-09-11.

You must never paywall a person's own appreciation. It has to be there at 3am for whoever needs
it, with nothing in the way. That is not negotiable, and it now applies to the whole product:
contributing is free, the vault is free, and booking the reveal is free.

The growth loop does not change. Contributing was always free and the vault was always free;
the loop in §5 — a contributor is shown their own empty vault at the end — never depended on
money. What changes is that booking a reveal no longer requires anything beyond picking the
day.

One rule from the earlier reasoning survives, because it was never really about money: **once a
reveal is scheduled, it fires.** Nothing checked at firing time may stop a booked birthday. A
missed birthday is not recoverable. See `TECH.md` §7.1 and `RUNBOOK.md` §0.

---

## 4. v1 scope

Ship exactly this. Nothing else.

**Organizer**
- Create a collection: recipient's name, birthday, a photo, a deadline. Or — added 2026-09-11 —
  point it at **someone you have collected for before**, and it lands in the vault they already
  have (§3, Door A). That list is your own past recipients and nothing else; there is no lookup,
  no search and no directory.
- Get a link. Share it wherever they already talk to people.
- See who has written, nudge who has not.
- Book the reveal: pick the day. Nothing is charged — the product is free (§3). Once the day is
  set, the reveal happens.

**Contributor** (web, no install — non-negotiable)
- Open link → see who it's for → pick a prompt → write → optionally attach a photo → done.
- Under two minutes. No account required.
- At the end, and only at the end: *"Someone could be collecting these for you too."* → their
  own empty vault.

**Recipient**
- Reveal on the day. Messages one at a time, never a scrolling wall.
- **One vault, for life.** A second collection — this year's, or a different organizer's — is
  added to it, after being asked (§3, Door B). Never a second account.
- Android app: the vault. Read, revisit, archive per contributor.
- **iPhone: a native app, decided 2026-09-13.** Until it ships, an iPhone recipient has the
  read-only web vault and no offline copy — which is C1 unmet for them, and the largest
  single gap in the product (`docs/review/STUDY-FREE-2026-09-12.md` [F8]). It is native
  rather than a PWA because the recipient is the person this exists for, and the shared
  module already carries a commented iOS target for it. See `GLOBAL.md`.
- **Add their own** — photo, note, milestone, or a saved screenshot of a kind message. Four
  types, one flow. This is the wide-vault decision (`FEATURES.md` §1.1) and it means a vault is
  never empty, even before anyone has written for its owner.
- Export everything, any time, no account needed to keep it.

**Not in v1:** voice, video, widget, search, themes, print, trusted circle, direct messages,
bulk import, and anything resembling a feed.

*iOS left this list on 2026-09-13* — see the recipient bullets above and `GLOBAL.md`.

**Never:** AI drafting or polishing of message content.

### 4.1 The writing flow — the specificity mechanic

The contributor **never sees a blank box.** They pick a memory anchor:

- *A time they showed up for you*
- *Something they're good at that they don't know they're good at*
- *A moment with them you still think about*
- *Something they said that stuck*
- *Something that would have gone worse without them*

**Final wording, per-anchor field labels, worked examples, the nudge rules and the Hindi
translations are now in `PROMPTS.md`.** The sketch below is superseded by it.

Then a two-part scaffold, not one field:

```
What happened          →  [ the concrete event ]
Why it mattered        →  [ what it meant to you ]
```

Splitting the field is the whole trick. A single box invites a summary; two boxes force an event
and then its meaning. Add a live worked example on screen, and a gentle nudge — not a block —
when a submission is very short or contains only adjectives.

**Success criterion:** a stranger reading a message can tell what actually happened.

### 4.2 The moment-of-need flow

- **One message at a time.** A scrollable wall of praise reads as noise and invites dismissal;
  a single message, alone on the screen, has to be dealt with. This matters more than it sounds.
- **Widget** (Stage 2): one message on the home screen. Ambient. No opening required.
- **One affordance in the app** for "right now" — serves one message, not a list.
- **Crisis resources**, quietly reachable from that screen, from v1 onward. Not a banner, not
  alarming, always one tap away. This is the duty of care from `IDEA.md` §6.1 and it costs a day.
- **No mood detection, no inference, not ever.** It is creepy, it is wrong more than it is right,
  and it is exactly what would drag you into the regulated category you are deliberately avoiding.

---

## 5. Stack

> **Superseded by `TECH.md` (2026-09-08)**, which decides this properly. Summary retained below.

Chosen for one solo developer with an existing Android pipeline.

- **Contributor flow: web.** Forcing an install on the contributor would kill the loop outright.
  This is the highest-traffic surface and it must open instantly from a shared link.
- **Vault: native Android** (Kotlin / Compose). Plays to your existing pipeline and personal Play
  account, and the widget in Stage 2 is a native capability.
- **iOS: not in v1.** It is a real gap — gift collections cross platforms and some recipients will
  be on iPhone. Mitigation: the reveal and a read-only vault work on the web for everyone, so an
  iPhone recipient is served, just not as well. Revisit at Stage 2.
- **Backend:** managed, boring, minimal. You need collections, uploads, and a scheduler for
  reveals and nudges. Do not build infrastructure at this stage.
- **Privacy policy URL** must be hosted on a domain independent of the unsettled company name —
  it gets baked into builds and Play Console, and changing it later forces a re-release.

---

## 6. The one decision I would most want challenged

**Not shipping E2EE in v1.** `IDEA.md` §6.3 says privacy is the product, and this softens that.

The argument for softening it: **for this app, durability beats secrecy.** With true E2EE, a lost
device means a permanently lost vault — the messages are unrecoverable, including from people who
have since died. For a product whose entire promise is *this will be here when you need it*, that
is a worse failure than the risk it prevents. E2EE also makes the web contributor flow harder,
kills organizer moderation, and makes support nearly impossible for a solo developer.

So v1 gets: **encrypted at rest, no analytics on message content ever, no human or automated
reading of messages, full export at any time, and all of that stated loudly.** That is a real,
defensible privacy position and it is still far ahead of the category.

The plan is to revisit E2EE at Stage 3, when clinicians start asking — by which point recovery
can be solved properly with an escrowed key rather than a warning dialog nobody reads.

**Corrected 2026-09-08 — recovery is not the hard blocker.** Moderation is. `FEATURES.md` §4.6
makes organizer moderation of every message a v1 non-negotiable, and true E2EE makes server-side
moderation impossible. So E2EE at Stage 3 forces a choice that must be written down now, because
it constrains the client architecture far more than key escrow does: either **move moderation
onto the organizer's device**, or **apply E2EE only to items after reveal**, leaving pre-reveal
items server-readable.

**If you disagree, this is the decision to overturn now**, because it is the one that is genuinely
expensive to reverse later.

---

## 7. Name direction

Still open, but the constraints are now clear enough to search properly.

It should sound like **a keepsake, not a clinic and not a productivity app.** Avoid: anything with
*mind*, *well*, *care*, *therapy*, *heal*; anything that sounds like a to-do app; anything that
describes the mechanism ("vault", "box", "archive" all read as storage, and storage is not the
point). Aim for warmth and a slight physicality — the feeling of a thing you keep.

Unchecked candidates, purely as direction: *Keepsake*, *Kindly*, *Held*, *Warmly*, *Bloom Letters*,
*The Long Reply*. All need trademark and Play-listing checks before any of them means anything.

---

## 8. Still open

- ~~**Market.**~~ **Decided 2026-09-08: both India and global.** Dual-market means i18n from
  day one and the primary database in Mumbai. See `TECH.md` §3.
- ~~**Price point.**~~ **Closed 2026-09-11: there is no price.** The product is free — payments
  were removed entirely by the owner's decision.
- **Reveal mechanics** — does the recipient get everything at once on the day, or spread out?
  Spreading it out is probably better for the vault and worse for the gift moment. Test in Stage 0.

---

## 9. Next steps

1. **Run Stage 0.** Pick 3–5 real birthdays in the next two months. A form and a hand-made page
   is enough. Collect the corpus.
2. **Write the five prompts properly** (§4.1) and test them in those real collections. This is the
   highest-leverage design work in the entire project.
3. ~~Decide market and price.~~ Market decided 2026-09-08 (`TECH.md` §3); there is no price —
   the product is free (2026-09-11).
4. Then, and only then, scope the build.

No code until step 1 produces messages you can read.
