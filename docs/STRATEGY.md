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

You are testing three things and nothing else:

| Question | What a pass looks like |
| --- | --- |
| Will contributors actually write? | >60% of people asked submit something |
| Do the prompts force specificity? | Most messages contain a concrete event, not adjectives |
| Does the reveal land? | Recipients react strongly and unprompted; some ask to do one |

**Cost:** a few weekends. **Value:** you get a real corpus of messages to design against, which
is the single thing you cannot get any other way. Do not skip this. The empty-box failure mode
in `IDEA.md` §7 is precisely the thing this stage catches before it costs you six months.

**Gate to Stage 1:** contributors write, and the messages are specific.

### Stage 1 — The gift product

Organizer-led birthday collections. Web contributor form, Android vault app, free.
Scoped in §4 below.

**Gate to Stage 2:** organizers repeat (a person who ran one collection runs another), and
contributors open their own empty vault at a measurable rate. That second number is the viral
loop; if it is near zero the loop is imaginary and growth has to be bought.

### Stage 2 — The vault becomes something you keep

This is where therapeutic value actually lands, and it is where most of the hard design is.

- **Home-screen widget** — one message, rotating, user controls the rotation.
- **Voice notes** — the highest-value medium in the whole product. Held back from v1 only for
  scope, not because it is optional.
- **Per-contributor controls** — archive, hide, "never surface unprompted." (`IDEA.md` §6.2)
- **Messages outside occasions** — someone can add to your vault any day, not just birthdays.
- **Annual re-collection** — the birthday comes round again. This is what makes the vault
  *grow*, and it is the entire difference between this and Kudoboard.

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
- Create a collection: recipient's name, birthday, a photo, a deadline.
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
- Android app: the vault. Read, revisit, archive per contributor.
- **Add their own** — photo, note, milestone, or a saved screenshot of a kind message. Four
  types, one flow. This is the wide-vault decision (`FEATURES.md` §1.1) and it means a vault is
  never empty, even before anyone has written for its owner.
- Export everything, any time, no account needed to keep it.

**Not in v1:** voice, video, widget, search, themes, print, trusted circle, direct messages,
bulk import, iOS, and anything resembling a feed.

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
