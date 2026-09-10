# Fonts — Android

> Lives here rather than in `src/main/res/font/` because AAPT2 rejects any file in a resource
> directory that is not a resource: `The file name must end with .xml, .ttf, .ttc or .otf`.

Six faces ship in `src/main/res/font/`. They are the **same six files** the contributor web app
self-hosts (`web/static/fonts/`) — the first four converted from WOFF2 back to TTF because
Android resources cannot read WOFF2, the two Indic additions taken straight from the upstream
TTFs the web app's WOFF2s were wrapped from. Nothing was added, removed or re-drawn either way.

That sameness is the point. `DESIGN.md` §2 requires the visual design to be pixel-identical on
Android and iOS, and §10 puts the contributor form in the same design language — so a message
must render in the same face whether it is being written in a browser or read in the app. No SF
Pro, no Roboto-by-default.

| File | Family | Role (`DESIGN.md` §4) | Axes | Bytes |
| --- | --- | --- | --- | --- |
| `source_serif_4_variable.ttf` | Source Serif 4 | **Body.** The message itself | `wght` 200–900, `opsz` 8–60 | 1,209,484 |
| `source_serif_4_italic_variable.ttf` | Source Serif 4 Italic | Body, italic | `wght` 200–900, `opsz` 8–60 | 855,408 |
| `instrument_sans_variable.ttf` | Instrument Sans | **UI**, used sparingly — names, dates, navigation | `wght` 400–700, `wdth` 75–100 | 194,336 |
| `noto_serif_devanagari_variable.ttf` | Noto Serif Devanagari | **Hindi** (and Marathi, Nepali) | `wght` 100–900, `wdth` 62.5–100 | 757,692 |
| `noto_serif_gurmukhi_variable.ttf` | Noto Serif Gurmukhi | **Punjabi** | `wght` 100–900 (no `wdth`) | 144,664 |
| `noto_serif_tamil_variable.ttf` | Noto Serif Tamil | **Tamil** | `wght` 100–900, `wdth` 62.5–100 | 420,124 |

All five families are OFL 1.1. The licence texts ship beside the sources they came from, in
`web/static/fonts/OFL-*.txt`.

## These are FULL FACES. Do not subset them.

`DESIGN.md` §4.1 is explicit: naive subsetting strips `GSUB`/`GPOS` and destroys shaping, so
Devanagari renders as the **wrong** glyphs rather than as missing ones — a far worse failure,
because it looks like text. Verified after conversion: every table survives, glyph counts are
unchanged (1,463 / 1,093 / 501 / 1,269 / 627 / 506) and both `GSUB` and `GPOS` are present in all
six.

`android { androidResources { noCompress += "ttf" } }` in `androidApp/build.gradle.kts` keeps
them intact and memory-mappable through packaging.

## Provenance, and how to reproduce

Upstream is the `google/fonts` repository, `main` branch — the first four fetched 2026-09-08,
Gurmukhi and Tamil on 2026-09-10. See `web/static/fonts/README.md` for the exact `curl` lines.
The WOFF2 → TTF step (needed only for the first four) used `fontTools` with no subsetter
involved, so no table can be lost:

```python
from fontTools.ttLib import TTFont
f = TTFont("web/static/fonts/NotoSerifDevanagari-Variable.woff2")
f.flavor = None                      # unwrap WOFF2, keep every table
f.save("androidApp/src/main/res/font/noto_serif_devanagari_variable.ttf")
```

Filenames are lowercase-with-underscores because Android resource names must match
`[a-z0-9_]+`; the family and axis are kept in the name so the file is recognisable next to its
WOFF2 twin.

## They are variable fonts, and that is load-bearing

`minSdk` is 26, which is exactly where Android gained `fontVariationSettings`. Each entry in
`AvType.kt` names an explicit `wght` instance:

```kotlin
Font(R.font.source_serif_4_variable, FontWeight.W600, variationSettings = variable(FontWeight.W600))
```

Never rely on synthesis. Synthetic bold smears a serif's stems, and on Devanagari it breaks
conjunct shaping outright.

`opsz` is left at each face's default (20 for Source Serif 4), which sits inside the 17–19sp
range the body tokens use. If the type scale ever moves far from that, wire `opsz` to the
resolved font size rather than picking a new default here.

## The Gurmukhi and Tamil gap is closed

`DESIGN.md` §4.1 named it as real milestone-1 work. All three parts are now done together:

1. **The faces.** `noto_serif_gurmukhi_variable.ttf` and `noto_serif_tamil_variable.ttf`, from
   ```
   $base/ofl/notoserifgurmukhi/NotoSerifGurmukhi%5Bwght%5D.ttf
   $base/ofl/notoseriftamil/NotoSerifTamil%5Bwdth,wght%5D.ttf
   ```
   Note the Gurmukhi filename: it has a **`wght` axis only**. An earlier revision of this file
   guessed `[wdth,wght]`, and that URL 404s. No conversion step was needed — upstream ships TTF,
   and the web app's WOFF2s are wraps of these same bytes.

2. **The tokens.** `shared/design/type.json` carries `messageGurmukhi` (18.5sp / 1.64) and
   `messageTamil` (18sp / 1.78), each authored from its own face's measured metrics and neither
   derived from `message` or from `messageIndic` — Gurmukhi's script-block ink is +947/-306 per
   em against Devanagari's +931/-390 and Tamil's +953/-443, so the three genuinely differ.

3. **The wiring.** `NotoSerifGurmukhi` / `NotoSerifTamil` in `AvType.kt`, two branches in
   `avFontFamily`, and `messageToken()` in `ui/support/Primitives.kt` routing `pa` and `ta`.
   `MessageTokenScriptTest` pins the routing, including the negative case that used to be the
   bug: no Indic tag may reach `AvType.message`.

**Still open:** `res/xml/locales_config.xml` offers only `en` and `hi`. Its comment says `pa` and
`ta` go in "in the same commit as the faces", but offering a per-app language also needs
translated UI strings, which do not exist yet — that is a separate decision, not a font problem.

**Not verified:** no Punjabi or Tamil string has been rendered on a device or emulator. `GSUB`
and `GPOS` are verified present and the glyph counts verified unchanged, but table presence is
not the same as correct conjuncts on screen.

## What Android cannot do that the web can

`web/src/lib/styles/fonts.css` reconciles all six faces' vertical metrics with `ascent-override`
and `descent-override`, so a mixed-script line does not jump. **Android has no equivalent for a
bundled font resource.** The nearest thing is what `AvType.kt` does: an `em` line height (a
multiplier, never a fixed dp) plus `LineHeightStyle.Alignment.Center`, which centres each line
box and keeps the baseline steady between faces at the same size.

The same file also cannot express the web's `unicode-range` fallback chain: a Compose
`FontFamily` is a weight/style list, not a per-script one. A Devanagari word inside an otherwise
Latin string therefore does *not* pick up the bundled Devanagari face. Script selection happens
one level up instead — an item's `body_lang` chooses `AvType.message`, `messageIndic`,
`messageGurmukhi` or `messageTamil`. Whole-message language is the common case by a very wide margin, but this is a real difference
from the web and worth knowing before someone spends a day looking for the bug.
