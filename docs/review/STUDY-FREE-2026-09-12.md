# Product study — what "free" obliges, forbids, and leaves missing

2026-09-12. Commissioned to find missing features and enhancements, with **free as a
stated USP**.

Scope note: this is a **feature-level** study. `STUDY-IMPROVEMENTS.md` (2026-09-11) covers
defects and small corrections and is not repeated here. Where an item below depends on one
of those 22, it says so.

---

## 0. The argument: free is not yet a USP, it is currently a liability

`STRATEGY.md` §3 decided free on ethical grounds — *"you must never paywall a person's own
appreciation"* — and that reasoning is sound and should not be reopened. But an ethical
stance and a differentiator are different things, and the gap between them is unbuilt.

The category this competes in (group cards, tribute pages, memory books) charges the
organizer per board or per video. Free is therefore a real wedge **for the organizer**, who
is the person who would otherwise pay. *Verify current competitor pricing before using any
number in positioning — it is not recorded anywhere in these docs and should not be asserted
from memory.*

The problem is what free means to the **recipient and the contributors**, who are being
asked to hand an unknown maker the most intimate thing they will write this year. For that
audience, "free" does not read as generosity. It reads as:

> *Then how do you make money from my mother's words?*

`IDEA.md` §6.3 says privacy is the product. Free, unexplained, actively attacks that.
A paid product answers the funding question by existing; a free one has to answer it out
loud. **Today nothing in the product answers it at all** — there is no page, no sentence,
and no commitment anywhere in the codebase that says how this survives or what is never
done with the contents.

So the first missing feature is not a feature:

> **[F1] A plain-language answer to "why is this free, and what do you do with these
> messages?", reachable from the contributor form, the reveal, and the vault.**
>
> Three sentences, in the product's own register, saying: what it costs to run and who
> pays; that the contents are never read, never used to train anything, and never sold;
> and that a full copy can be taken out at any time with no account (already true —
> `ExportScreen.kt` ships).
>
> Half of this has landed since `STUDY-IMPROVEMENTS.md` [16]: the privacy sentences now
> render on `/o/account` **and** on the claim path, which is where a recipient actually
> decides. What is still missing everywhere is the **funding** half — a search of the whole
> tree finds no sentence explaining why the product costs nothing — and the
> **contributor's** reach: `/c/[token]` is where 30–60 people form their entire impression
> of what this is, and it says nothing about either.

Until that exists, every other free-related decision below is weaker than it needs to be.

---

## 1. Free's unpaid bills — what removing payment obliges you to build sooner

A card number is the cheapest accountability signal in consumer software. It is not much,
but it is a real cost to an abuser and a real identity hint. **The free decision deletes
it**, and the product has not yet absorbed that.

`TECH.md` §7 already names the true scaling risk correctly — *"what actually breaks at
scale is not infrastructure: abuse moderation, and support"* — and free makes both arrive
earlier and larger. `FEATURES.md` §4.6 currently schedules most of the countermeasures at
Stage 2. **Free moves them to Stage 1.**

| Obligation | Today | Why free changes the timing |
|---|---|---|
| **[F2] Per-vault storage quota** | **Does not exist anywhere.** Per-item media bytes and per-item count are capped; total per vault is unbounded | The one unbounded cost vector in a free product. A single actor can consume the entire R2 free tier. A cap, with an honest message, costs a day |
| **[F3] Abuse detection on open links** | Stage 2. Rate limits exist (`submit: 60/600s`) and are per-address | Rate limiting is not abuse detection. An open, unauthenticated, no-account write endpoint with no payment friction is the softest target in the product |
| **[F4] Impersonation** | Stage 2 — and `submit_contribution` trusts `p_author_person_id` from an unauthenticated caller if the row exists (`STUDY-IMPROVEMENTS.md` [8]) | Writing a message that appears to come from a named person, into the vault of someone grieving, is the worst thing this product can be used for. It is currently a primitive, not a hypothetical |
| **[F5] Report → a queue a human actually works** | Report is Stage 1; there is no queue, rota, or SLA | Free means no support contract and no revenue per user to fund review. The process has to be cheap *by design*, decided before volume, not after |
| **[F6] Minors, and coercion** | Both Stage 2 | Unchanged in substance by free, but they sit in the same review capacity as the above, and that capacity is now the binding constraint rather than money |

**Finding:** the free decision of 2026-09-11 was recorded in `STRATEGY.md` but never
propagated into `FEATURES.md` §4.6's staging. That reconciliation is overdue and is the
highest-value hour in this document.

---

## 2. The three holes in the product as built

Ranked by how much of the product's own stated purpose they leave unserved.

### [F7] A loved one cannot put anything in unprompted — the most-asked-for missing feature

`FEATURES.md` §4.1 has *"Direct message into someone's existing vault"* and *"Standalone
'write something for X' link, no collection"* at **Stage 2**. Everything today needs an
organizer to open a collection first, which means contribution only happens when there is
an occasion and someone willing to organise it.

This was gated partly because payment attached to collections. **That reason is gone.**

It is also the single cheapest growth mechanism the product has: the person most likely to
write something unprompted is someone who has *just finished writing one* and been shown
their own empty vault — the loop `STRATEGY.md` §5 already depends on.

The hard part is not the schema (items already stand alone with their own provenance,
`FEATURES.md` §3). It is: **with no organizer in the loop, who moderates?** Three options,
in preference order:

1. **Recipient-moderated on arrival** — it lands held; the owner sees "someone wrote
   something" and decides. Preserves the mandatory-moderation rule, moves the role to the
   only other person with standing. Risk: the notification itself is a vector (a hostile
   sender gets a guaranteed "X wrote you something" to your lock screen).
2. **Only from an existing relationship** — a person already in the vault, previously
   approved, may send again without review. Narrow, safe, and the natural reading of
   "trusted circle" (§4.7) arriving early.
3. Open, unmoderated. **No.** Contradicts §4.6's first line.

Recommend **(2) first** — it is small, it is safe, and it turns every past contributor
into a returning one. **(1)** needs the notification design thought through and should
follow.

### [F8] Half of all recipients get a materially worse product, and it is not the free half

iOS is *"not in v1"* (`FEATURES.md` §5). An iPhone recipient today gets the read-only web
vault: no offline vault, no moment-of-need surfacing, and no ambient presence.

(`STUDY-IMPROVEMENTS.md` [2] has since shipped and shipped well — `/v/[vaultToken]` renders
`CrisisResources.svelte` from `crisis-directory.generated.ts`, generated from the shared
Kotlin directory rather than transcribed, so there is one verified list and no fork. The
gap below is what remains after that.)

The recipient is the person the entire product exists for. Free removes the price barrier
and leaves a platform barrier in its place, and the platform barrier falls on a group that
did not choose it.

This is the largest single piece of missing work in the product and the most expensive.
It does not have to be a native app to stop being a second-class experience: an installable
PWA with an offline cache and a home-screen presence closes most of the gap at a fraction
of the cost, and the shared module's split already assumes the vault reader is portable.
**Decide explicitly**, and if the answer is "web for now", say so in `STRATEGY.md` §4 so
the absence is a decision and not an oversight.

### [F9] Problem 2 of the three founding problems is unsolved in v1

`IDEA.md` names three problems. Problem 2 is **retrieval at the moment of need** — *"a
vault you have to remember is a vault you never open when it would help"*. In v1 the only
way to reach it is to remember the app, open it, and tap. That is precisely the failure
mode the problem statement describes.

Widget, scheduled nudge, and *"I need this right now"* are all Stage 2 (`FEATURES.md`
§4.4). `STUDY-IMPROVEMENTS.md` [21] recommends writing the honest sentence admitting this,
and proposes the cheap half-step: **a static launcher shortcut straight into
`MomentOfNeedScreen`**, which needs no widget, no background work, and no new permission.

Take the half-step now. It is hours, not weeks, and it converts "open the app, find the
thing" into one long-press. The real widget can wait for the Stage 0 answer to
`STUDY-IMPROVEMENTS.md` [22](1) — *would you put this on your home screen, and who else
sees your home screen?* — which is the question that decides whether the widget is a
feature or a privacy incident.

---

## 3. Enhancements worth their cost, ranked

### [F10] Voice notes — the highest-value medium, and free makes it affordable

`FEATURES.md` §4.2 calls voice *"the answer to the blank page, and the highest-value
medium"* and puts it at Stage 2. `AUDIO` already exists in `ItemType` on both sides; there
is no recorder anywhere.

Three reasons to promote it:

- **It removes the literacy and typing barrier.** The first market is India, across three
  scripts, and the contributor set for a grandmother's birthday includes people who will
  not type a paragraph in any of them. The current answer for them is that a younger
  relative types it for them — which `STUDY-IMPROVEMENTS.md` [22](2) asks Stage 0 to
  measure precisely because it changes this decision.
- **It is the most specific medium.** Spoken appreciation is less generic than typed; the
  two-field scaffold exists to fight exactly the genericness that speech naturally avoids.
- **It is cheap.** Opus at 24kbps is ~180KB/minute. A hundred voice notes is ~18MB, inside
  the existing ~11MB/vault assumption's error bars. This is the one rich medium that does
  not threaten the free model.

Gate it on the Stage 0 refusal-to-type measurement, exactly as [22](3) says. If spoken
contributions come back more specific, voice stops being Stage 2 and becomes fundamental.

### [F11] Annual re-collection — the retention engine, half-built already

The model half shipped at Stage 1 (a second collection can land in an existing vault,
Doors A and B). What is missing is the *prompting* — `FEATURES.md` §4.5's organizer annual
reminder, at Stage 2.

Without it this is a one-shot product: one birthday, one collection, and nothing brings
anyone back a year later. With it, every collection seeds the next one. The expensive part
is already done.

Note it depends on a working reminder channel, which `STUDY-IMPROVEMENTS.md` [9] shows does
not exist yet — three screens currently promise a delivery the product does not perform.
That fix is a prerequisite, and it carries the `.ics` half-step that needs no email at all.

### [F12] Give the contributor back their own words

A contributor writes the most specific thing they have said about someone in years, and
keeps nothing. They get a receipt link — which exists to *revoke*, not to keep.

Offer, on the sent panel: *keep a copy of what you wrote.* It costs almost nothing, and it
converts the growth loop's ask from "start your own empty vault" into "here is something
already yours" — a gift rather than a request.

`STUDY-IMPROVEMENTS.md` [12] has shipped: `/` is now a real page in `EmptyStateScreen`'s
order, correctly refusing `/o/signin` as the destination and drawing no row for a Play
listing that does not exist. So the loop has a destination. What it still lacks is a reason
to walk through the door at the one moment the person is most disposed to — and their own
words, in their hand, is a better reason than an empty room.

### [F13] Search — small, and now unblocked

`STRATEGY.md` §6 ruled out E2EE partly because it kills organizer moderation. The
consequence nobody has cashed in: with server-side encryption, **server-side search is
possible**, including on web, where `TECH.md` ruled it out for v1 because there is no local
corpus. Low priority against everything above, but it is no longer blocked, and a vault of
200 messages without search is a drawer.

---

## 4. What free forbids, and one thing the docs have not reconciled

### [F14] The printed book is incompatible with the free decision as written

`FEATURES.md` §4.3 lists **Printed book** at Stage 2, in bold. `STRATEGY.md` §3 says *"no
payments, ever, in this codebase"*.

A printed book has a per-unit physical cost. It cannot be free, and it cannot be charged
for. **These two decisions have not been reconciled**, and the feature table still carries
the pre-2026-09-11 assumption.

The resolution is better than either: ship **a print-ready PDF export** the owner takes to
any printer they like. It is free, it involves no payment path, no fulfilment, no returns,
and no per-unit cost — and it is strictly more honest, because the owner keeps control of
their own words end to end. It is also mostly the export feature already owed under §4.3.

### [F15] Video is the feature that breaks the model — keep it out

The ~11MB mature vault assumption (`TECH.md` §7) holds because media is compressed photos
and short voice. Video is 10–100× that. At 1M vaults the R2 line goes from ~$170/month to
somewhere that forces a paywall — i.e. it forces the one decision the owner has ruled out.

Keep video at Stage 2 or later, and when it is reconsidered, consider a hard per-vault
cap rather than an open door. **Free is a constraint on media policy, and that should be
written down in `TECH.md` §7 rather than rediscovered.**

### [F16] The therapist referral channel needs a decision under free

`FEATURES.md` §4.5 has *"Therapist referral channel"* at Stage 3. Under a free product
this is ambiguous in a way that matters: a *paid* referral channel is a revenue model that
monetises vulnerable users, which is worse than a subscription and contradicts the entire
ethic. A *free* one is a support and liability burden with no funding.

Do not build it until §5 below is decided. Flagged here so it is not inherited unexamined
into Stage 3, where `IDEA.md` §6.1's duty of care makes it much harder to reverse.

---

## 5. How it stays free — the decision this study cannot make

Free forever is a promise, and a promise needs a mechanism. The options, honestly
assessed:

| Option | Preserves the ethic | Realistic |
|---|---|---|
| **Institutional/clinical licensing** — free for individuals, paid for the Stage 3 clinical channel | **Yes** — no individual is ever paywalled | Yes, and `STRATEGY.md` already stages toward clinical |
| Donations (the Signal model) | Yes | Needs a legal entity and a real audience first |
| Grants (mental-health adjacent) | Yes | Plausible; slow; a distraction pre-Stage 1 |
| Ads | No | Incompatible with `IDEA.md` §6.3 |
| Selling or training on contents | No | Incompatible with the product's existence |

**Recommendation: state "free for individuals, forever" as the commitment, and reserve
institutional licensing as the funding path.** It is the only option that funds the product
without paywalling a single person's appreciation, and it is where the staging already
points. Writing it down turns "free" from an unexplained oddity into a stated, defensible
position — which is what [F1] needs in order to say anything.

A second decision worth taking deliberately: **open-sourcing the client.** For a free
product holding intimate data, verifiable code is the strongest available answer to *"what
do you do with my mother's words?"* — much stronger than a privacy policy. It costs the
repository's privacy and nothing else, since there is no proprietary advantage in a
Compose vault reader. It would make [F1] checkable rather than merely stated.

---

## 6. Recommended order

**Before Stage 0** (hours to a day each, and all of them cheap):

1. **[F1]** The three sentences about why it is free, where a recipient will read them.
2. **Reconcile `FEATURES.md` §4.6 staging with the free decision** — the Part 1 table.
3. **[F2]** Per-vault storage quota. The only unbounded cost in a free product.
4. **[F14]** Replace "printed book" with "print-ready PDF export" in `FEATURES.md`.
5. **[F9]** The launcher shortcut into the moment-of-need screen.

**Stage 1, in this order:**

6. **[F4]** Impersonation — close `submit_contribution`'s trust of a caller-supplied person.
7. **[F12]** Give the contributor a copy of their own words (and fix the loop's destination).
8. **[F7](2)** Let an already-approved person write again without a collection.
9. **[F11]** Annual re-collection prompting, after `STUDY-IMPROVEMENTS.md` [9]'s reminder fix.

**Decide, do not build yet:**

10. **[F5]** Who works the report queue, and what the SLA is.
11. **[F8]** iOS: native, PWA, or an explicit "web for now" written into `STRATEGY.md` §4.
12. **[F10]** Voice — gated on the Stage 0 refusal-to-type measurement, [22](3).
13. **§5** The funding commitment, and whether the client is open-sourced.

---

## What this study deliberately does not recommend

AI drafting (`FEATURES.md` §4.2 says **Never**, and it is right); anything resembling a
feed, counter, streak or badge (`DESIGN.md` §13); mood inference or detection of any kind
(`STRATEGY.md` §3 decision 9); notifying anyone that the owner is struggling
(`FEATURES.md` §4.7, explicitly rejected); and any paid individual tier.

Every one of those was challenged and survived. None should be reopened by this document.
