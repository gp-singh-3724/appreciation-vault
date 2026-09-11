# Decisions taken after the product study, 2026-09-11

The 8-lens product study returned "the shape is right — run Stage 0", with ONE fundamental
change and two questions only the owner could answer. Both are answered here. These decisions
are to be folded into STRATEGY.md and FEATURES.md once the improvement workflow that currently
owns those files has finished.

---

## 1. Recurrence uses BOTH doors

**The problem.** `public.create_collection` mints a fresh person AND a fresh vault for every
collection, unconditionally, while `0001_schema.sql:211` declares one vault per person. Both can
only be true if a person receives at most one collection in their life. Because
`app.adopt_person`'s emptiness scan counts `collection.organizer_person_id`,
`item.author_person_id` and `relationship.person_id`, this bites in **month one, not year two**:
organize one collection and you can never receive one on that account; seed your own vault and
the same; claim year one and year two tells you verbatim to "sign in with an address you have
not used here before". The owner's first cohort of friends organizing for each other are
precisely the people who can never receive.

**The decision: build both doors.**

**Door A — target an existing recipient at creation.** When an organizer creates a collection
they may point it at a person they have already collected for. No claim step, and ZERO rows
move. This is the year-two birthday that `STRATEGY.md` §3 calls the entire wedge, and it is the
cheap correct answer for the same-organizer case.

**Door B — consented join at claim.** A claim by an account that already holds a vault here ends
in an explicit, consented, logged join — "These 14 messages were collected for you. Add them to
your vault?" — never in "make a second account". This covers a different organizer each year,
the self-seeder who later receives, and the organizer who later receives.

**Why both, and why each stays simple:** each door handles only its own case. Door A never moves
a row, so it cannot get a cross-vault migration wrong. Door B is the only path that moves rows,
so all the care goes there and nowhere else.

**Non-negotiable constraints on Door B**, from the study:
- The join is NEVER automatic at claim. Today a leaker who already has a vault here — every
  organizer, every self-seeder, i.e. exactly the people in the WhatsApp group — bounces off
  AV004. Auto-adoption would serve them instead, spend the link, lock out the real recipient by
  AV003, and leave repair as surgical un-re-homing out of a third party's intimate vault.
  Consent plus a manifest are what make a cross-vault move survivable.
- The move is REVERSIBLE, with a manifest in `recovery_event` recording collection, from-vault,
  to-vault and key_version, plus a RUNBOOK section. `item.collection_id` identifies every row it
  moved, and that undo is where "nothing is lost" is actually at stake.
- The dead-end strings go: `claim/+page.svelte:71-80`, `values/strings.xml:77`, RUNBOOK §5.3,
  and `schedule/+page.svelte`'s "whether or not anyone ever collects for them again".

**Still to decide, alongside the contract:** what `block` means when two person rows turn out to
be one human across merged collections. `public.block_contributor` keys on `(vault_id,
person_id)` and removes items by `author_person_id`, so a block set on one half does not hold
for the other — a hole in the one safety control `IDEA.md` §6.2 demands. The answer may land
after the code, but it must be written before the merge is offered.

---

## 2. The first pilot cohort includes iPhone recipients

**The decision.** Recruit whoever has a birthday; do not restrict the cohort to Android
recipients.

**The consequence, accepted deliberately.** For an iPhone recipient the web vault is not a
fallback, it is their entire vault. So two improvements stop being nice-to-haves and become
hard prerequisites before a real recipient is invited:

- **Item 15** — what a claimed recipient owns on the web must be true and must stop being a
  bearer link someone else can revoke. Note the constraint that survived challenge: reveal links
  and vault tokens NEVER expire, on purpose. The fix is giving the account a readable door, not
  taking the link away.
- **Item 2** — crisis resources on the web vault. On Android the helpline sits in
  `MomentOfNeedScreen`; an iPhone recipient reaches none of it, which contradicts the product's
  own duty-of-care rule (`IDEA.md` §6.1).

Both are in the improvement workflow already. Neither may be deferred while iPhone recipients
are in the cohort.
