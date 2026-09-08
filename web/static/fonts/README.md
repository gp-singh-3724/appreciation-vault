# Fonts

Self-hosted, because DESIGN.md §2 requires identical typography on every
platform — no SF Pro, no Roboto-by-default. All three families are OFL 1.1;
the licence text ships beside them in this directory, as the OFL requires.

## What is here

| File | Family | Axes | Bytes |
| --- | --- | --- | --- |
| `SourceSerif4-Variable.woff2` | Source Serif 4 | `opsz` 8–60, `wght` 200–900 | 427,480 |
| `SourceSerif4-Italic-Variable.woff2` | Source Serif 4 Italic | `opsz` 8–60, `wght` 200–900 | 346,324 |
| `InstrumentSans-Variable.woff2` | Instrument Sans | `wdth` 75–100, `wght` 400–700 | 88,728 |
| `NotoSerifDevanagari-Variable.woff2` | Noto Serif Devanagari | `wdth` 62.5–100, `wght` 100–900 | 301,444 |

Roles (DESIGN.md §4): Source Serif 4 is the body — a humanist serif, so a
message reads as a letter rather than as an interface. Instrument Sans is UI
only and used sparingly: names, dates, navigation. Noto Serif Devanagari carries
Hindi.

`@font-face`, `unicode-range` and the vertical-metric overrides are in
`web/src/lib/styles/fonts.css`, with the measurements they were derived from.

## These are FULL FACES. Do not subset them.

DESIGN.md §4.1: naive subsetting strips `GSUB`/`GPOS` and destroys shaping — the
text renders as *wrong* glyphs, not as missing ones. That applies to the Indic
face above all, and it is the reason these were **not** taken from the Google
Fonts CSS API, which serves per-script slices.

Every file here is the complete upstream variable TTF re-wrapped as WOFF2, with
no glyph removal and no table stripping. `unicode-range` in `fonts.css` is a
*load switch*, not a description of what is inside the files.

## Provenance and how to reproduce

Upstream is the `google/fonts` repository, `main` branch, fetched 2026-09-08.

```sh
base=https://raw.githubusercontent.com/google/fonts/main
curl -L -o SourceSerif4.ttf            "$base/ofl/sourceserif4/SourceSerif4%5Bopsz,wght%5D.ttf"
curl -L -o SourceSerif4-Italic.ttf     "$base/ofl/sourceserif4/SourceSerif4-Italic%5Bopsz,wght%5D.ttf"
curl -L -o InstrumentSans.ttf          "$base/ofl/instrumentsans/InstrumentSans%5Bwdth,wght%5D.ttf"
curl -L -o NotoSerifDevanagari.ttf     "$base/ofl/notoserifdevanagari/NotoSerifDevanagari%5Bwdth,wght%5D.ttf"
```

Converted with `fontTools` (no subsetter involved, so no table can be lost):

```python
from fontTools.ttLib import TTFont
f = TTFont("NotoSerifDevanagari.ttf")
f.flavor = "woff2"
f.save("NotoSerifDevanagari-Variable.woff2")
```

Licences: `OFL-sourceserif4.txt`, `OFL-instrumentsans.txt`,
`OFL-notoserifdevanagari.txt`.

## Known gap — Gurmukhi and Tamil are still missing

DESIGN.md §4.1 names this explicitly: the design canvas carries Devanagari only,
and Gurmukhi and Tamil faces are still owed. TECH.md §3.1 says contributors will
write in Hindi, Punjabi *and* Tamil, so a Punjabi or Tamil message currently
falls through to a system font mid-message — the exact failure §4.1 warns about.

To close it, fetch and convert exactly as above:

```
$base/ofl/notoserifgurmukhi/NotoSerifGurmukhi%5Bwdth,wght%5D.ttf
$base/ofl/notoseriftamil/NotoSerifTamil%5Bwdth,wght%5D.ttf
```

then add two `@font-face` blocks in `fonts.css` with the same
`ascent-override` / `descent-override` / `line-gap-override` as the others, and
these ranges:

- Gurmukhi: `U+0A00-0A7F, U+0951-0952, U+0964-0965, U+200C-200D, U+20B9, U+25CC, U+262C, U+A830-A839`
- Tamil: `U+0964-0965, U+0B82-0BFA, U+200C-200D, U+20B9, U+25CC, U+A8F1`

Re-measure each new face's `typo` ascender/descender before assuming the shared
box still fits; the note at the top of `fonts.css` shows the method.

## Not verified

- **Optical size match between scripts.** Noto Serif Devanagari's x-height is
  623 against Source Serif 4's 475, so Devanagari reads larger at the same
  `font-size`. `size-adjust` is deliberately left unset: it needs a visual check
  against real Hindi text, not a computed ratio.
- **Rendering on cheap Android devices** (TECH.md §3.1), which is where the
  fallback behaviour actually matters.
