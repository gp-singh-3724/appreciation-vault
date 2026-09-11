# Decision brief — what should *block* mean when one human is several person rows?

**Status: OPEN. This brief does not decide it; it makes the decision cheap to take.**
**Raised by:** the 8-lens product study, 2026-09-11 (`STUDY-IMPROVEMENTS.md`), and left open by
the owner's decision on the two doors (`DECISIONS-2026-09-11.md` §1, last paragraph: *"the answer
may land after the code, but it must be written before the merge is offered"*).
**Decided in:** `FEATURES.md` §4.6 once the owner picks. Until then §4.6 states the current
behaviour and says the question is open.
**The control at stake:** `IDEA.md` §6.2 — "messages arrive from people who later become an ex,
become abusive, or die" — and `FEATURES.md` §4.6, *"Recipient can block a contributor and remove
their items"*, Stage 1. This is the one safety control the recipient holds in their own hands.

---

## 1. The question in one paragraph

A recipient reads a message, recognises the author, and blocks them. `block_contributor` marks
**one `person` row** blocked and removes items by **that one `author_person_id`**. But one human
is routinely several person rows in this schema, and after `FEATURES.md` §3.2 lets more than one
collection land in a vault, they are several person rows *inside the same vault*. So a block can
hold for this year's message from an abusive ex and silently not hold for last year's, in the same
vault, on the same screen. The recipient has no way to know that, because the product never told
them a block is scoped to a row rather than a person.

---

## 2. Ground truth — verified against the migrations, not remembered

**What a block does today.** `public.block_contributor(p_vault_id, p_person_id, p_remove_items)`
(`supabase/migrations/0003_functions.sql:448`):

- upserts `relationship (vault_id, person_id)` to `state = 'blocked'`, `blocked_at = now()`,
  `surfaceable_unprompted_default = false`;
- if `p_remove_items` (default **true**), loops every `item` where
  `vault_id = p_vault_id and author_person_id = p_person_id` and calls `app.remove_item`
  (`0003_functions.sql:396`), which writes a contentless tombstone, quarantines media with a
  7-day R2 grace, and **`delete from public.item`**.

Two properties of that, both load-bearing for everything below:

1. **A removal is a deletion.** The words are gone. Recovery is a restore from backup (`RUNBOOK.md`
   §4), which is a whole-database operation, not a per-item one. A block that fans out to the
   wrong person destroys a third party's messages in someone else's vault.
2. **Nothing un-blocks.** `authenticated` has `grant update (kind, state, permissions,
   surfaceable_unprompted_default)` on `relationship` (`0002_rls.sql:446`) — `blocked_at` is
   deliberately *not* in that list (`0002_rls.sql:290`) — while
   `relationship_blocked_at_shape` requires `(state = 'blocked') = (blocked_at is not null)`
   (`0001_schema.sql:783`). So moving a relationship out of `blocked` fails its check constraint
   from any client. Un-blocking is a `service_role` operation and has no runbook section.

**Why one human is several rows.** `submit_contribution` (`0003_functions.sql:297`) inserts a
**fresh `person` row on every submission** unless the caller passes a `p_author_person_id` that
already exists — which is itself an impersonation primitive the study flagged separately. So:

- one aunt writing **twice in one collection** is already two person rows, today, before any of
  this. A block on one leaves the other message standing. **The hole predates the two doors.**
- after `FEATURES.md` §3.2, collections from different organizers land in one vault, so the same
  human reappears once per collection — and the rows are not even siblings of the same origin.

**What identity material exists to match on.** `public.person` is `id`, `auth_user_id`
(**null** for every contributor, for ever — `TECH.md` §8: contributors never authenticate),
`display_name` (free text, self-asserted, 1–120 chars, never verified), `timezone`, `locale`.
That is the whole list. There is no email, no phone, no device id, no contact record, and there is
not going to be one: no contacts, no friend list, no phone identity, no directory is the shape of
the product, not an unfinished part of it. `submitted_via_link_id` and `collection_id` say which
link a message came through, which is an origin, not an identity — forty people share one link.

**So the honest framing:** this is not "match the same human across rows and block them all." The
product has no identity to match on and is not going to acquire one. It is: *given only a
self-asserted name and the owner's own recognition, what should the one irreversible safety
control do?*

---

## 3. The options

### Option A — status quo: block the person row

Block exactly the `(vault_id, person_id)` the recipient acted on. Ship §3.2 unchanged.

- **Cost:** none. It is written, tested and shipping.
- **Fails to protect against:** the case the control exists for. An abusive ex who wrote in two
  collections is blocked in one of them. The recipient believes they are safe and is not, which is
  worse than knowing the limit, because the whole value of a hope box is that opening it is safe.
  With §3.2 this stops being rare: the self-seeder, the organizer-turned-recipient and the
  second-year birthday all produce multi-collection vaults.
- **Reversible:** the block itself, only by `service_role`. The item removal, not at all.
- **Honest only if** the UI stops saying "block this person" and says what it does.

### Option B — fan out by normalised display name, automatically

Block every `person` row in **this vault** whose `display_name` normalises equal (trim, casefold,
collapse whitespace, Unicode NFKC) and remove their items too.

- **Cost:** small in code — one extra predicate inside `block_contributor`. Large in blast radius.
- **Fails to protect against:** an abuser who types a different name next year. It is the one
  field they control completely and it costs them nothing to change, so the option defends against
  the accident (the same person genuinely typing the same name) and not against the adversary
  (the person the control exists for).
- **Actively creates a new harm:** two Priyas. In the dual-market family case this is not a corner
  — a 30–60 person Indian family collection routinely contains two people with the same first
  name, and `submit_contribution` defaults a blank name to `'Someone'`, so **every anonymous
  contributor in the vault normalises to the same string.** Blocking one `Someone` would delete
  every unnamed message in the vault, silently, including from people who have since died.
- **Reversible:** no. This is the option where irreversibility and false positives meet.
- **Verdict if taken:** it must not ship with `p_remove_items = true` on the fanned-out rows, and
  `'Someone'` and every blank-equivalent must be excluded from matching by name.

### Option C — ask the recipient at block time

Block the row they acted on, then show the other candidate rows in their vault that *might* be the
same person — same normalised name, or same collection — as a short list of what each one wrote
(the occasion and date, never the body), and let the recipient tick the ones that are the same
human. One screen, one extra tap, no inference.

- **Cost:** one screen, per-platform (Android owns per-person controls in v1); a candidate query;
  and the design work to make it calm rather than alarming at the worst moment in the product.
  It is the most expensive option, and roughly a day of UI plus a day of copy.
- **Fails to protect against:** a renamed abuser whose other rows the recipient does not
  *recognise* from the occasion and date alone. But the recipient is the only party in the system
  who actually knows who these people are, so this is the option that fails least often, and when
  it fails it fails visibly — the recipient saw the list and did not tick it.
- **Reversible:** the fan-out is a decision the recipient made with the list in front of them,
  which is as reversible as a human judgement gets. The deletion underneath is still permanent.
- **Note:** this is the only option that is honest about the limit *while* the person is using the
  control, which is where honesty is worth anything.

### Option D — fix the root: one contributor, one person row per collection

Stop minting a person row per submission. Dedupe within a collection at submit time (normalised
name + the link the message came through), so one aunt writing twice is one row.

- **Cost:** a change to `submit_contribution` and a backfill. It is also already half-required by
  the study's item 8 — `authorNames` reads "Priya, Priya and Arjun" on the organizer's own
  moderation screen today for exactly this reason — so part of this cost is already going to be
  paid for a different reason.
- **Fails to protect against:** the cross-collection case, which is the one §3.2 creates. It
  shrinks the hole to its pre-2026-09-11 size; it does not close it.
- **Reversible:** yes — it changes what future rows look like and touches no existing content.
- **Note:** it is a *prerequisite-shaped* option rather than an answer. It makes B and C
  materially better (fewer candidates, fewer false pairs) and makes A less wrong.

### Option E — block at the source instead of the author

Treat the block as "nothing more from this collection / this link": revoke the collection link and
mark the collection's contributions blocked, rather than chasing the human.

- **Cost:** small. The machinery exists (`revoke_collection_link`).
- **Fails to protect against:** the actual request. It punishes forty innocent contributors for
  one author and does nothing about the message already sitting in the vault. It is the wrong
  granularity for "remove their items", which is what `FEATURES.md` §4.6 promises.
- **Reversible:** yes, entirely.
- **Keep it as:** a *second* control for the organizer during collection, not as the recipient's
  block.

### Option F — give contributors a verified identity

Collect an email or phone at submit so rows can be matched reliably.

- **Cost:** the growth loop. `TECH.md` §8 — "any auth wall on the contributor flow breaks the
  growth loop outright" — and it would make the product hold contact details for 30–60 relatives
  per collection, which is precisely the data `IDEA.md` §6.3 says is the moat for *not* holding.
- **Listed only to be closed.** It is the answer a normal product would reach for and it is out of
  bounds here. Whatever is chosen must work with a self-asserted name and nothing else.

---

## 4. Side by side

| | What it protects | What it misses | Blast radius if wrong | Reversible | Cost |
| --- | --- | --- | --- | --- | --- |
| **A** status quo | the row acted on | every other row of the same human | none | block: `service_role` only; deletion: never | none |
| **B** name fan-out | same-name repeats, accidental | a renamed abuser | **high** — two Priyas, and every `'Someone'` | no | small code, large risk |
| **C** ask at block time | everything the recipient recognises | what they do not recognise | low — they chose it, seeing the list | judgement, not silence | ~2 days, per platform |
| **D** dedupe at submit | repeats within one collection | across collections | none | yes | medium; partly owed anyway |
| **E** block the source | future submissions | the item already in the vault | 40 innocent contributors | yes | small |
| **F** verified identity | all of it | — | the product | — | out of bounds |

A and C are the two real candidates. D is worth doing under whichever of them wins. B is the
option that looks cheapest on the way in and is the only one that can destroy a third party's
messages without anyone deciding to.

---

## 5. True regardless of which is chosen

1. **Say what the block does, in the UI, in the words it actually does it in.** "You will not see
   anything else from this message's author" is true today. "Block this person" is not.
2. **A block must be undoable by support before any fan-out ships.** There is no way back from
   `blocked` today without `service_role` and there is no runbook section for it. If a block can
   ever cover more rows than the recipient pointed at, the un-block has to exist first.
3. **Decide `p_remove_items` separately from the block.** Blocking is a state change and is cheap
   to be wrong about; removal is a deletion and is not. The default is `true` today.
4. **Whatever is chosen must hold across both doors.** Door A lands a second collection in the
   vault directly and Door B joins one in — both produce the multi-row vault. A rule that only
   fires at join time would leave Door A's vaults unprotected, which is the same class of bug as
   the one this brief is about.
5. **A name match is never evidence, only a candidate.** Nothing in this product may treat two
   equal `display_name` values as the same human without a human saying so.

---

## 6. What the owner is being asked

> When a recipient blocks the author of a message, and other messages in the same vault were
> written by what looks like the same person: **does the product act on them, ask about them, or
> leave them alone?**

Ask it that way and it is answerable in a sentence. The three answers are B, C and A, in that
order. The recommended sequencing, if the answer is not obvious: take **A** plus rule 1 (honest
words) now so nothing ships that overstates the control, do **D** alongside the organizer-
attribution work that already needs it, and hold **C** for the first time a real recipient needs
it — which, at a 12–50 person pilot, you will hear about directly rather than infer.

**Do not let this block the two doors.** It is a pre-existing hole that §3.2 widens, not one it
opens, and the mitigation for the widening is the decision above plus honest copy — not delaying
the change that unforecloses recurrence.
