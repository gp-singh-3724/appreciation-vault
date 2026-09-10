# Fonts

Self-hosted, because DESIGN.md §2 requires identical typography on every
platform — no SF Pro, no Roboto-by-default. All five families are OFL 1.1;
the licence text ships beside them in this directory, as the OFL requires.

## What is here

| File | Family | Axes | Bytes |
| --- | --- | --- | --- |
| `SourceSerif4-Variable.woff2` | Source Serif 4 | `opsz` 8–60, `wght` 200–900 | 427,480 |
| `SourceSerif4-Italic-Variable.woff2` | Source Serif 4 Italic | `opsz` 8–60, `wght` 200–900 | 346,324 |
| `InstrumentSans-Variable.woff2` | Instrument Sans | `wdth` 75–100, `wght` 400–700 | 88,728 |
| `NotoSerifDevanagari-Variable.woff2` | Noto Serif Devanagari | `wdth` 62.5–100, `wght` 100–900 | 301,444 |
| `NotoSerifGurmukhi-Variable.woff2` | Noto Serif Gurmukhi | `wght` 100–900 (**no `wdth` axis**) | 68,080 |
| `NotoSerifTamil-Variable.woff2` | Noto Serif Tamil | `wdth` 62.5–100, `wght` 100–900 | 185,448 |

Roles (DESIGN.md §4): Source Serif 4 is the body — a humanist serif, so a
message reads as a letter rather than as an interface. Instrument Sans is UI
only and used sparingly: names, dates, navigation. The three Noto Serif Indic
faces carry Hindi, Punjabi and Tamil — the three scripts §4.1 makes a day-one
requirement.

`@font-face`, `unicode-range` and the vertical-metric overrides are in
`web/src/lib/styles/fonts.css`, with the measurements they were derived from.

## These are FULL FACES. Do not subset them.

DESIGN.md §4.1: naive subsetting strips `GSUB`/`GPOS` and destroys shaping — the
text renders as *wrong* glyphs, not as missing ones. That applies to the three
Indic faces above all, and it is the reason these were **not** taken from the Google
Fonts CSS API, which serves per-script slices.

Every file here is the complete upstream variable TTF re-wrapped as WOFF2, with
no glyph removal and no table stripping. `unicode-range` in `fonts.css` is a
*load switch*, not a description of what is inside the files.

## Provenance and how to reproduce

Upstream is the `google/fonts` repository, `main` branch. The first four were
fetched 2026-09-08; Gurmukhi and Tamil on 2026-09-10.

```sh
base=https://raw.githubusercontent.com/google/fonts/main
curl -L -o SourceSerif4.ttf            "$base/ofl/sourceserif4/SourceSerif4%5Bopsz,wght%5D.ttf"
curl -L -o SourceSerif4-Italic.ttf     "$base/ofl/sourceserif4/SourceSerif4-Italic%5Bopsz,wght%5D.ttf"
curl -L -o InstrumentSans.ttf          "$base/ofl/instrumentsans/InstrumentSans%5Bwdth,wght%5D.ttf"
curl -L -o NotoSerifDevanagari.ttf     "$base/ofl/notoserifdevanagari/NotoSerifDevanagari%5Bwdth,wght%5D.ttf"
curl -L -o NotoSerifGurmukhi.ttf       "$base/ofl/notoserifgurmukhi/NotoSerifGurmukhi%5Bwght%5D.ttf"
curl -L -o NotoSerifTamil.ttf          "$base/ofl/notoseriftamil/NotoSerifTamil%5Bwdth,wght%5D.ttf"
```

Note the Gurmukhi filename: upstream ships `NotoSerifGurmukhi[wght].ttf`, with
**one** axis. An earlier revision of this file guessed `[wdth,wght]` and that
URL 404s.

Converted with `fontTools` (no subsetter involved, so no table can be lost):

```python
from fontTools.ttLib import TTFont
f = TTFont("NotoSerifDevanagari.ttf")
f.flavor = "woff2"
f.save("NotoSerifDevanagari-Variable.woff2")
```

Licences: `OFL-sourceserif4.txt`, `OFL-instrumentsans.txt`,
`OFL-notoserifdevanagari.txt`, `OFL-notoserifgurmukhi.txt`,
`OFL-notoseriftamil.txt`.

## The Gurmukhi/Tamil face gap is closed

DESIGN.md §4.1 named it: the design canvas carried Devanagari only, so a
Punjabi or Tamil message fell through to a system font mid-message. Both faces
now ship, both `@font-face` blocks are in `fonts.css` with the **same**
`ascent-override: 103.6%` / `descent-override: 39%` / `line-gap-override: 0%`
as the other four, and `type.json` carries a `messageGurmukhi` and a
`messageTamil` role authored from these files' own metrics.

Shipping the files is not by itself enough to make a `pa`/`ta` message reach
them, and it is worth naming the step that is: `unicode-range` only picks
between the families a surface's **own** `font-family` lists. Every surface
that renders a message overrides the inherited `--av-font-serif` with a token
(`--av-type-message-family`, `--av-type-prose-input-family`), and those resolve
to `--av-font-body`. So all three Indic faces are on `families.body.stack` and
`families.ui.stack` in `shared/design/type.json`, which is what the generator
emits into `--av-font-body` / `--av-font-ui`. With them there the face is
correct on every surface unconditionally; without them the browser fell through
Source Serif 4's Latin-only `unicode-range` and Georgia's empty Gurmukhi/Tamil
coverage to the platform serif — the exact failure §4.1 calls a day-one one.

Measured from the shipped files (all `unitsPerEm` 1000), which is what those
two roles were authored against:

| face | typo asc/desc | script-block ink | x-height | cap |
| --- | --- | --- | --- | --- |
| Noto Serif Gurmukhi | 1006 / -428 | U+0A00–0A7F: +947 / -306 | 536 | 622 |
| Noto Serif Tamil | 1069 / -492 | U+0B80–0BFF: +953 / -443 | 554 | 829 |

The shared box was **not** widened to fit Tamil's -443, because widening it
moves every existing baseline. Tamil overhangs it by 0.053em and draws into the
leading instead; `fonts.css` shows the arithmetic and
`MessageTokenScriptTest` asserts the multiplier stays above the value that
would clip.

The `unicode-range` values in `fonts.css` differ in one place from what an
earlier revision of this file suggested: **U+A8F1 is not in Noto Serif Tamil's
cmap** and was removed from the Tamil range. Claiming a codepoint the face
cannot draw only yields a tofu from the wrong family.

## Still open

- **Web token routing — size and leading, not face.** The generator emits
  `--av-type-message-gurmukhi-*` and `--av-type-message-tamil-*`, but
  `src/lib/components/**/MessageCard.svelte` and `ScaffoldField.svelte` still
  branch on Devanagari alone (a `DEVANAGARI` set, `/^(hi|mr|ne|sa)\b/`,
  `html[lang='hi']`). A `pa`/`ta` message therefore renders in the **right
  face** — `--av-font-body` now carries all three, so `unicode-range` resolves
  it whatever the surface — at the **Latin size and leading**: 19px/1.56
  instead of the authored 18.5/1.64 and 18/1.78. Nothing clips at 1.56 (it
  clears the 1.426em content box, and its 0.067em half-leading clears Tamil's
  0.053em overhang), so this is a fidelity gap, not a rendering bug. Android's
  side of this is done — `messageToken()` in `ui/support/Primitives.kt`.
- **`res/xml/locales_config.xml`** still offers only `en` and `hi`. It says it
  is waiting on the faces, but adding `pa`/`ta` also needs translated UI
  strings, which is a separate piece of work.

## Not verified

- **Optical size match between scripts.** x-heights are Source Serif 4 475,
  Gurmukhi 536, Tamil 554, Devanagari 623, so every Indic face reads larger
  than Latin at the same `font-size`. `size-adjust` is deliberately left unset
  on all three: it needs a visual check against real text in each script, not a
  computed ratio. The `message*` roles compensate with size (19 / 18.5 / 18 /
  18sp) — a judgement, not a measurement.
- **Shaping.** `GSUB`/`GPOS` are verified present and the glyph count is
  verified unchanged through the WOFF2 wrap, but no Punjabi or Tamil string has
  been rendered and looked at. Table presence is not the same as correct
  conjuncts on screen.
- **Rendering on cheap Android devices** (TECH.md §3.1), which is where the
  fallback behaviour actually matters.
