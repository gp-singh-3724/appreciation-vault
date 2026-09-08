# Appreciation Vault — Design System

**Status:** Direction decided 2026-09-08.
**Read first:** `FEATURES.md` (what exists), `TECH.md` §4 (native UI per platform).

---

## 1. Decisions

| Question | Decision |
| --- | --- |
| Platform relationship | **Identical custom design on both**, with two carve-outs (§2) |
| Aesthetic | **Warm tactile** — the message is an object with edges and weight |
| Imagery | **None.** Type and the user's own photos only. No illustration, no stock |
| Reveal | **Full ceremony**, parameterised by occasion (§7) |

### 1.1 What these three imply together

No illustration, no stock imagery, *and* full ceremony means **the ceremony must be
choreography, not decoration.** Motion, typography, haptics and the contributor's own photo do
all the work. There are no graphics to lean on. Harder to execute, far better if landed, and
structurally impossible to look generic.

### 1.2 The bar

The content is the emotional payload. A message from someone's dead mother arrives inside this
UI. **Anything that draws attention to the container subtracts from the product.** Measure
against Kindle, Things, Overcast — not against apps that win awards for expressiveness.

For this product, "better than the platform standard" means **less design, executed exactly** —
fewer elements, specified precisely, with obsessive attention to reading and motion.

---

## 2. Identical on both — and the two carve-outs

The visual design is pixel-identical on Android and iOS. Two exceptions, both invisible:

- **Android system back gesture** and **iOS edge-swipe back** are both honoured.
- **Share sheet, keyboard behaviour and text selection** use the platform's own.

These are muscle memory, not aesthetics. Nothing about honouring them is visible, and breaking
them gets noticed hardest at exactly the 3am moment the product exists for.

**Consequence — bundle your own fonts.** Identical typography on both platforms means no SF Pro
(iOS-only) and no Roboto-by-default. Bundle an embeddable, openly-licensed family. See §4.

---

## 3. Warm tactile, done so it does not date

The stated risk of this direction is that skeuomorphism ages badly. One principle prevents it:

> **Weight comes from motion, not texture.**

The card feels like a real object because it *moves* like one — momentum, settling, slight
resistance. Not because it carries a paper-grain bitmap or a faux-leather fill. Texture dates in
about three years; physics does not.

Rules:

- **No texture images.** No paper grain, no noise overlays, no material photography.
- **One material, used consistently.** The card. Do not multiply metaphors — no envelopes *and*
  paper *and* wood. A single physical idea, everywhere.
- **Warmth comes from colour temperature**, not from decoration.
- **Edges and elevation are restrained.** A card reads as an object through a soft, tight shadow
  and a defined edge — not a 2011 drop shadow.
- **No affordance chrome on the card.** No visible buttons on the message itself. Actions live
  outside the object.

---

## 4. Typography

Reading is the product, so the type system carries more weight than the colour system.

- **Body: a humanist serif.** It reads as a letter rather than an interface, which is precisely
  the register wanted. Modern, not fusty.
- **UI: a neutral sans**, used sparingly — names, dates, navigation.
- **Generous measure and leading.** The message is the screen; treat it like a page, not a label.

### 4.1 Indic coverage is a day-one requirement, not a Stage 2 concern

`TECH.md` §3 committed to both India and global. **Contributors will write in Hindi, Punjabi and
Tamil.** A Latin-only serif breaks the design for a large share of the market — falling back to a
system font mid-message destroys the entire tactile illusion in the one place it matters.

**Choose a family with Devanagari, Gurmukhi and Tamil coverage before choosing one you like for
Latin.** The Noto Serif / Noto Sans families cover everything and are OFL-licensed and
embeddable; a Latin serif paired with matched Noto Indic faces also works, provided the vertical
metrics are reconciled so mixed-script messages do not jump.

Test the type ramp with real Devanagari and Gurmukhi text from the start. Indic scripts have
taller line boxes than Latin, and a card sized against English will clip.

**Known gap:** the design canvas currently carries Devanagari only. **Gurmukhi and Tamil faces
are still missing**, along with the vertical-metric reconciliation that stops mixed-script
messages jumping. That is real milestone-1 work, not a later polish task.

**Do not subset the Indic fonts.** Naive subsetting strips the `GSUB`/`GPOS` tables and destroys
shaping — the text renders as wrong glyphs, not as missing ones. Ship the full faces, loaded per
script via `unicode-range` on web.

---

## 5. Colour

Warm neutrals throughout. Never pure white, never pure black.

- **Ground:** warm off-white, paper-adjacent.
- **Card:** a half-step from the ground, separated by edge and shadow rather than by contrast.
- **Ink:** a soft near-black with warmth in it. Pure `#000` is cold and reads as digital.
- **Accent:** one, and it appears essentially only during the ceremony.

### 5.1 Dark mode is designed, not inverted

**This is the specific failure mode of a warm palette.** Inverting warm neutrals produces cold
dark — the exact opposite of the intent. Dark mode must be authored separately: a dim warm room,
not a black void. Warm charcoal ground, card a step lighter, warm off-white ink.

Dark mode is not a variant here. **It is the primary mode**, because this app's most important
hour is 2–4am. Design it first and derive light from it if anything.

### 5.2 Contrast

Warm, low-contrast palettes drift below accessible thresholds almost by default. **Every text
pair must be validated at WCAG AA (4.5:1)** in both modes. This is the most likely place for
this aesthetic to fail people, and it fails them silently.

---

## 6. Motion

- **Spring physics, slightly over-damped.** Weighted and calm. Nothing bouncy, nothing elastic.
- **Slower than instinct.** Card movements around 300–450ms — deliberately unhurried. Speed reads
  as an interface; weight reads as an object.
- **Cards move like paper being moved**, not like screens sliding. Momentum and settling.
- **No celebratory motion outside the reveal.** Ever.
- **Respect Reduce Motion.** A full ceremony is genuinely harmful with a vestibular disorder. The
  reduced variant must still feel like an occasion — a cross-fade with held timing, not a
  disabled feature.

---

## 7. The reveal ceremony

The one place expressive design is correct. Built from choreography, since there is no imagery.

- **A held pause before anything happens.** Anticipation is most of the ceremony.
- **Cards arrive and settle** with weight, one at a time, advanced by the reader.
- **Haptics on each settle** — Core Haptics on iOS, `VibrationEffect` on Android. Soft impact.
- **Sound is opt-in, off by default.** A reveal may be opened on a train.
- **Progress is a physical stack**, not a progress bar. You can see how much is left because you
  can see the cards.
- **The stack settles into the vault** at the end — the gift becoming the thing you keep.

### 7.1 Parameterised by occasion

Ceremony intensity is a **token, not a hardcoded flow**: `ceremony.intensity = full | gentle | none`.

Birthday is `full`, which covers all of v1. But Stage 2 adds "someone going through a hard time"
(`FEATURES.md` §4.1), and celebratory choreography lands badly there. Parameterising now is
nearly free; retrofitting it means rebuilding the most complex animation in the product.

---

## 8. Screens, in priority order

1. **The empty state.** The most important screen in the app — it is where the empty-box problem
   lives, and with the wide vault it is a *seeding* flow, not a shrug. It should offer the
   fastest possible route to a non-empty vault: import a screenshot, add a photo, write a note.
2. **The reveal.** §7.
3. **The reader** — one message at a time. Never a scrolling wall; a wall of praise reads as
   noise and invites dismissal.
4. **The moment of need** — one affordance, serves one card. Crisis resources one tap away,
   quiet and unalarming.
5. **Add your own item** — four types, one flow.
6. **The contributor web form** — different medium, same design language. §10.
7. **The widget.** §9.

---

## 9. The widget is a constraint, not a port

Glance and WidgetKit are severely restricted renderers — limited composables, awkward shadows,
no real motion. The widget is also **the single most important moment-of-need surface**, because
it requires no decision to open anything.

Design it as a **reduced expression of the same language**, from the start: the card edge
suggested by ground and border rather than shadow, type doing all the work. If the design only
survives at full fidelity, it does not survive where it matters most.

---

## 10. Real photographs, not art direction

Every photo in this product is a real one from a real phone — bad crops, low resolution,
screenshots of chats.

- **Never crop faces.** Aspect-preserving fit inside a maximum ratio.
- **Handle tall thin images.** Saved chat screenshots (`FEATURES.md` §4.1) are a supported item
  type and they are the wrong shape for a card. Decide this deliberately rather than discovering
  it in the pilot.
- **Warm placeholder while loading**, never a grey box or a spinner.
- **Assume no photo.** Photos are optional on every item; the card must be complete without one.

---

## 11. Accessibility

Contributors skew old — grandparents writing for grandchildren. This is a core audience, not an
edge case.

- **200% text scaling must not clip.** This is where card metaphors break: a fixed-height card
  with scaled text overflows. **Cards are content-sized from the first commit.** Retrofitting
  this means rewriting every layout.
- **Dynamic Type on iOS, font scaling on Android**, honoured throughout.
- **Reduce Motion**, per §6.
- **Contrast validated**, per §5.2.
- **Voice input is a first-class path**, not a fallback — it is also the eventual answer to the
  blank page (`FEATURES.md` §1.2).

---

## 12. Tokens, because components are built twice

`TECH.md` §4 chose native UI per platform, so **there is no shared component library.** The
design system must therefore live as **tokens plus a strict written spec**:

```
shared/design/*.json    ← AUTHORED. The only hand-edited design artefact.
  colour     light {} and dark {} as SIBLINGS with identical key sets
  type       scale, weights, measure, leading — validated with Indic text
  spacing · radius · elevation
  motion     {mass, stiffness, dampingRatio} — physics, not per-platform units
  ceremony   intensity per occasion
  contrast-pairs   which fg/bg pairs must pass AA, per mode
        │
   generated at build time (Kotlin, no Node in the Android path)
        ├─► shared/.../design/generated/Tokens.kt      committed
        └─► web/src/lib/styles/tokens.generated.css    committed
```

**The directory is exactly where this section always put it; only the format is JSON.** The web
app cannot read Kotlin, so tokens are authored language-neutrally and generated to both.

**Three gates that fail the build**, because a design system that degrades quietly is worse than
none:

1. **Light/dark key parity.** A key present in one mode and not the other fails the build. There
   is no inheritance and no fallback mode.
2. **No colour maths in the generator — at all.** No `lighten()`, `darken()`, `mix()`. It is
   deliberately absent so it cannot be reached for. §5.1 says dark is authored; this enforces it.
3. **WCAG AA contrast.** §5.2 warns this palette fails silently. Compute it at generation time
   and fail below 4.5:1. This is the highest value-per-line code in the whole system.

**Motion is authored once as physics** — `{mass, stiffness, dampingRatio}` — and emitted three
ways: Compose `spring()`, Svelte's `Spring` (a *different* normalised parameterisation — convert
it, never eyeball it), and a fitted CSS bezier for non-ceremony transitions only.

**Line-height emits as a multiplier, never a fixed dp or px** — a fixed value clips Devanagari
and Gurmukhi line boxes.

Design accordingly: **fewer, simpler components, specified precisely enough that two
implementations do not drift.** Every component needs a written spec, not just a mockup —
a Figma frame does not tell a SwiftUI implementation what the spring damping is.

---

## 13. The constitution — never build these

Not style preferences. Any one of these damages the product's premise.

- **No counters, streaks or badges.** A number turns love into a score, and the moment someone
  reads their vault as a score the premise is dead. This is the easiest way to destroy this
  product, and every consumer design instinct pushes toward it.
- **No red dots or notification badges.** A red dot on a grief surface is grotesque.
- **No re-engagement manipulation.** No "your vault misses you", no fake deadline urgency on
  collections, no streak-loss anxiety.
- **No illustration, no stock imagery.** §1.
- **No celebratory motion outside the reveal.** §6.
- **No feed.** Ever. Not a scroll of praise, not an activity stream.

The product's claim is that it holds something genuine. A single dark pattern makes that claim a
lie, and users of *this* product will feel it faster than users of any other.
