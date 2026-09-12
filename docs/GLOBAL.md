# Going global

Decided 2026-09-13. This file records the constraints that outlive any one language or
market, so they are not rediscovered by someone committing to a launch.

`IDEA.md`, `STRATEGY.md`, `FEATURES.md`, `TECH.md`, `DESIGN.md` and `PROMPTS.md` still
govern. Nothing here overrides them; §1 in particular is `PROMPTS.md` §5 and §6.1 applied
to languages those sections did not have in view.

---

## 1. The gender rule — the constraint that decides which languages are cheap

**No string in this product may contain a predicate adjective or participle that agrees
with a person's gender.**

This is `PROMPTS.md` §5 ("always render the recipient's name, never a pronoun") and §6.1
(agree with an inanimate noun, not with the person) restated as a rule for every language,
because outside English and Hindi it stops being a translation detail and becomes the thing
that decides whether a language is a week of work or a month.

The product deliberately never knows the gender of either person. It has no field for it
and will not get one — `values-hi/strings.xml` says so in its own header: *"If a rewording
is needed, keep the agreement on the object. Do not add a gender field."*

**Anchors are authored, not translated.** A native writer rewrites each of the six anchors
in their own language under this rule. A mistranslated anchor does not fail loudly — it
starts quietly admitting the generic praise the anchors exist to defeat, and you cannot see
that in the corpus.

**The name stays.** Moving agreement onto an object does not mean dropping the person's
name, and §6.1's own worked example does both at once: *"जब अनन्या ने आपका साथ दिया"*
carries अनन्या while दिया agrees with साथ. So §5 ("always render the name") and §6.1
("agree with the object") are not in tension — a restructured line should still name the
person. Where a shipped string has lost the name, that is a question for the reviewer, not
a licence. Two such strings exist in Hindi today, both in anchor 2, and are listed in
`web/src/lib/messages-parity.test.mts`.

Worked examples, one per family:

| Language | The trap | The fix |
|---|---|---|
| Hindi | *अनन्या ... खड़ी रहीं* — खड़ी is feminine | Agree with साथ: *अनन्या ने आपका साथ दिया* |
| Spanish | *Algo en lo que Ananya es **buena/bueno*** | A verb phrase: *Algo que Ananya hace bien sin darse cuenta* |
| French | *Ananya est **venue/venu*** — the participle agrees with être | Restructure so the object carries it |
| German | — | No agreement on predicate adjectives. Nothing to do. |

**Cost ordering that follows.** This is not the same as market size, and it is the
counterintuitive part worth knowing before anyone picks a launch language:

- **Structurally free**: German, Dutch, Swedish, Danish, Norwegian, Finnish, Hungarian,
  Turkish, Japanese, Korean, Indonesian, English.
- **Needs re-authoring**: Spanish, French, Portuguese, Italian, Romanian, Polish, Czech,
  Russian, Ukrainian, Arabic, Hebrew.
- **Needs re-authoring *and* full RTL**: Arabic, Hebrew.

Enforcement today is one test — `RevealCopyTest.kt`, *"the hindi line agrees with the thing
written, not with a person"*. Every language added needs its equivalent, signed off by the
native writer, before that locale is offered.

---

## 2. What a new language actually has to supply

More than the message catalogue, which is why "add a language" is never a translation
ticket. As of 2026-09-13:

| Surface | Where | State |
|---|---|---|
| Contributor flow | `web/messages/{locale}.json` | 86 keys, en/hi in sync |
| **The anchors** | the same file | **29 keys** — 24 `prompt_*`, 5 `example_*` |
| Reveal + crisis copy | the catalogue, since 2026-09-13 | 26 keys, lifted out of two hand-rolled `STRINGS` objects |
| Organizer — collection screens | the catalogue, since 2026-09-13 | 115 keys, English only |
| Organizer — `account/**` | `web/src/routes/o/(signed-in)/account/**` | **still hardcoded English — 127 strings** |
| Android | `androidApp/src/main/res/values-{locale}/strings.xml` | 69 strings |

**`account/**` is deliberately left.** Phase 1.4 of the going-global plan rewrites exactly
those six screens to carry the owner-held key — the claim flow, the recovery code, the
handover. Extracting them now means extracting them twice and handing a translator strings
that are about to change. They are the last 127 of the original 229, and they come after
Phase 1.

**Extraction and translation are different jobs.** Everything extracted so far is English
only, declared key by key in `web/messages/pending.json`, which
`web/src/lib/messages-parity.test.mts` enforces: a key that is neither translated nor
declared fails the build, and a declared key that has since been translated fails too, so
the list can only be drained. Coverage prints in CI.

**The key-parity gate exists** — `web/src/lib/messages-parity.test.mts`, the same argument
as the light/dark token gate in `build-logic/tokens/Gates.kt`. It was written because the
claim in `ci.yml` that a missing Hindi string already failed CI was untrue: deleting an
anchor title compiled cleanly and served Hindi readers English. The web suite it lives in
was itself not running in CI until the same change.

---

## 3. Locale is reachable — and where it is not, on purpose

`LocaleSwitch` is mounted on `/c` (the contributor form) and `/v` (the vault). Both read
`getLocale()` all the way down, including the crisis block.

Deliberately **not** mounted:

- **`/r`, the reveal.** The page is one choreographed beat that `DESIGN.md` §7 owns. A
  control above its first frame is a design decision, and belongs to whoever owns that
  section.
- **`/o`, the organizer.** Its collection screens are now in the catalogue but nothing is
  translated yet, so a switch would still show English — a lever that appears to work and
  does not. It goes in when `pending.json` drains, along with `account/**`.

Android has no in-app switcher and `locales_config.xml` offers only `en` and `hi`. Adding a
locale there needs `ACTION_APP_LOCALE_SETTINGS` and translated strings in the same change —
`FONTS.md` records that the faces landed but the strings did not.

---

## 4. Scripts, fonts and RTL

Five families ship, covering Latin, Devanagari, Gurmukhi and Tamil. `fonts.css` imposes one
shared vertical box on all six faces and documents the consequences — Tamil overhangs it by
5.3%, so anything setting Tamil below ~1.53 line-height reintroduces clipping.

Two known gaps, both recorded rather than fixed:

- ~~Web per-script type routing branches on Devanagari only.~~ **Fixed 2026-09-13.**
  `lib/script.ts` carries Android's own language lists and `script.test.mts` reads
  `Primitives.kt` and fails if the two drift. The lists had already drifted three ways: one
  card had `doi`/`brx`, the other a four-language regex, and Android has `bho`, which
  neither had.
- **RTL is effectively absent.** `android:supportsRtl="true"` is declared and unexercised;
  the web sets no `dir` attribute anywhere and uses logical CSS properties in 7 files.
  Arabic and Hebrew are therefore their own project, not one more language — a new face,
  full mirroring in Compose and CSS, and bidi in a reader that mixes names with body text.
  `Primitives.kt` already excludes `pnb` because it is written in Shahmukhi, which is the
  same gap acknowledged from the other side.

---

## 5. Sharing does not assume one app

WhatsApp keeps a first-class affordance because it is where the link goes in India and
across the diaspora corridors. It is close to irrelevant in the United States, Japan and
Korea. Since 2026-09-13 the sentence and its destination are separate things: `words.ts`
composes the text, and `ShareLink.svelte` offers the device's own share sheet
(`navigator.share`) when the browser has one.

One caller must never pass `shareText`: the **recipient's own link** opens WhatsApp with
nothing in it, on purpose. See `words.ts:whatsappOpenHref` for why.

---

## 6. Crisis resources scale by verification, not by code

The code is already global-safe and tested: every region's list carries the worldwide
directories, an unknown or blank time zone lands on `INTERNATIONAL`, and
`listingFor('ATLANTIS')` falls back rather than returning nothing. Nine regions ship —
India, UK, US, Canada, Australia, New Zealand, Ireland, Singapore, International — and a
person in a country with no region gets the worldwide directories, never an empty screen
and never another country's number.

What does not scale by code is **dialling**. `RELEASE.md` §1.0 allows exactly two options
for a region whose numbers are undialled at the moment a stranger can install: dial them,
or delete the region and let it fall back. There is no third option, and it is independent
of whether Stage 0 runs.

**As of 2026-09-13 not one number in this product has been dialled** (`RELEASE.md`:162),
India included. Every market added multiplies that pass, and the quarterly re-check with
it. This is the recurring operational cost of going global, and under a free product there
is no revenue per region to fund it — which is an argument for claiming few regions and
letting the worldwide directories carry the rest.

---

## 7. Data residency

The Supabase region is permanent at creation and is Mumbai. EU personal data reaching India
needs a transfer mechanism; India has no EU adequacy decision.

Once bodies are sealed to an owner-held key after claim, what the server holds for a
claimed vault is ciphertext it cannot open, which materially shrinks that question — but
**not before claim**, where `open_for_moderation` requires readable bodies and moderation is
a v1 non-negotiable. That window is a legal question, not an engineering one. Do not assume
the crypto answers it.
