// `Font(..., variationSettings = …)` is still marked @ExperimentalTextApi. It is opted into at
// file scope rather than at each call because the alternative is worse than experimental: without
// explicit `wght` instances the platform SYNTHESISES weight, which smears a serif's stems and
// breaks Devanagari conjunct shaping outright (`DESIGN.md` §4.1). If the annotation is ever
// removed upstream, delete this line — nothing else here changes.
@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.example.vault.android.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.vault.R
import com.example.vault.shared.design.generated.AvFontFamily
import com.example.vault.shared.design.generated.AvTextStyle
import com.example.vault.shared.design.generated.AvType as Tokens

/**
 * Typography, resolved from the generated tokens.
 *
 * Reading is the product, so the type system carries more weight than the colour system
 * (`DESIGN.md` §4). Three things here are load-bearing and none of them are style preferences:
 *
 * 1. **The faces are bundled**, not the platform's. `DESIGN.md` §2 requires identical typography
 *    on Android and iOS, which rules out Roboto-by-default as firmly as it rules out SF Pro.
 * 2. **Line height is a multiplier**, expressed in `em`, never a dp. A fixed line height clips
 *    Devanagari and Gurmukhi line boxes, which are taller than Latin's (`DESIGN.md` §4.1). The
 *    token type says so in its own KDoc; this is where it would be quietly violated.
 * 3. **Nothing here fixes a height.** Sizes are `sp` and follow the reader's font scale all the
 *    way to 200% (`DESIGN.md` §11) — contributors skew old, so large type is the core case.
 */

// ── The faces ────────────────────────────────────────────────────────────────────────────────
//
// All four files in res/font are the COMPLETE upstream variable faces, byte-identical in glyph
// coverage to the WOFF2s the web app self-hosts (web/static/fonts/README.md carries the
// provenance and the exact conversion). They are NOT subset.
//
// `DESIGN.md` §4.1: naive subsetting strips GSUB/GPOS and destroys shaping — Devanagari then
// renders as the WRONG glyphs rather than as missing ones, which is a far worse failure because
// it looks like text. `android.androidResources.noCompress += "ttf"` in the build file keeps
// them intact through packaging.
//
// Each entry names an explicit `wght` instance rather than relying on synthesis. Synthetic bold
// on a serif smears the stems, and on Devanagari it breaks conjunct shaping outright.

private fun variable(weight: FontWeight, style: FontStyle = FontStyle.Normal) =
    FontVariation.Settings(weight, style)

/** Body — a humanist serif, so a message reads as a letter rather than as an interface (§4). */
private val SourceSerif4 = FontFamily(
    Font(R.font.source_serif_4_variable, FontWeight.W400, FontStyle.Normal, variationSettings = variable(FontWeight.W400)),
    Font(R.font.source_serif_4_variable, FontWeight.W600, FontStyle.Normal, variationSettings = variable(FontWeight.W600)),
    Font(R.font.source_serif_4_italic_variable, FontWeight.W400, FontStyle.Italic, variationSettings = variable(FontWeight.W400, FontStyle.Italic)),
    Font(R.font.source_serif_4_italic_variable, FontWeight.W600, FontStyle.Italic, variationSettings = variable(FontWeight.W600, FontStyle.Italic)),
)

/** UI — a neutral sans, used sparingly: names, dates, navigation (§4). */
private val InstrumentSans = FontFamily(
    Font(R.font.instrument_sans_variable, FontWeight.W400, FontStyle.Normal, variationSettings = variable(FontWeight.W400)),
    Font(R.font.instrument_sans_variable, FontWeight.W500, FontStyle.Normal, variationSettings = variable(FontWeight.W500)),
)

/**
 * Devanagari — Hindi, and with it Marathi and Nepali.
 *
 * The token set authors weight 400 only. 600 is registered anyway, from the same variable file:
 * if a caller ever asks for a heavier Devanagari run, an explicit `wght` instance is what it
 * gets, rather than the platform faking bold and destroying the conjuncts.
 */
private val NotoSerifDevanagari = FontFamily(
    Font(R.font.noto_serif_devanagari_variable, FontWeight.W400, FontStyle.Normal, variationSettings = variable(FontWeight.W400)),
    Font(R.font.noto_serif_devanagari_variable, FontWeight.W600, FontStyle.Normal, variationSettings = variable(FontWeight.W600)),
)

/**
 * Token family → bundled face.
 *
 * **Known gap, and it is the design system's, not this file's.** `DESIGN.md` §4.1 names it:
 * Gurmukhi and Tamil faces are still owed, so a Punjabi or Tamil message falls through to the
 * platform's fallback mid-message — the exact failure that section warns about. Closing it is a
 * new face in `res/font`, a `messageGurmukhi` / `messageTamil` token in `shared/design/type.json`
 * with reconciled vertical metrics, and a branch here. See `androidApp/FONTS.md`.
 *
 * Note also what Android cannot do that the web can: `FontFamily` is a weight/style list, not a
 * per-script fallback chain, so a Devanagari word inside an otherwise-Latin string does not
 * automatically pick up the bundled Devanagari face. Script selection happens one level up, at
 * the token — the body's `body_lang` chooses `message` or `messageIndic`.
 */
fun avFontFamily(family: AvFontFamily): FontFamily = when (family) {
    AvFontFamily.BODY -> SourceSerif4
    AvFontFamily.UI -> InstrumentSans
    AvFontFamily.DEVANAGARI -> NotoSerifDevanagari
}

// ── Token → TextStyle ────────────────────────────────────────────────────────────────────────

/**
 * A generated type token as a Compose [TextStyle]. **The only way text is styled in this app.**
 *
 * `lineHeight` is `token.lineHeight.em` — a multiplier of the resolved font size, so it scales
 * with the reader's text size and with the taller Indic line box instead of pinning either.
 *
 * `LineHeightStyle` is worth reading carefully:
 *
 * - `Trim.None` keeps the leading above the first line and below the last, so a message in a
 *   card is not optically jammed against the padding.
 * - `Alignment.Center` splits the extra leading evenly. This is the Android analogue of the
 *   shared ascent/descent box the web imposes with `ascent-override` (see
 *   `web/src/lib/styles/fonts.css`): Android gives no way to override a face's vertical metrics,
 *   so centring the line box is what stops a mixed-script paragraph — Latin attribution under a
 *   Devanagari message — from jumping between faces.
 *
 * `includeFontPadding = false` removes the legacy extra padding that would otherwise reintroduce
 * exactly that per-face asymmetry.
 */
@Composable
@ReadOnlyComposable
fun avText(token: AvTextStyle): TextStyle = avTextStyle(token)

/** The non-composable form, for previews, defaults and anywhere a composition is not running. */
fun avTextStyle(token: AvTextStyle): TextStyle = TextStyle(
    fontFamily = avFontFamily(token.family),
    fontSize = token.sizeSp.sp,
    fontWeight = FontWeight(token.weight),
    lineHeight = token.lineHeight.em,
    letterSpacing = token.trackingEm.em,
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None,
    ),
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

/**
 * The type scale, already resolved.
 *
 * A thin convenience over [avText] so a screen reads `AvTypography.message` rather than
 * `avText(AvType.message)`. Both are the same token; there is no second scale.
 */
object AvTypography {
    val message: TextStyle get() = avTextStyle(Tokens.message)
    val messageIndic: TextStyle get() = avTextStyle(Tokens.messageIndic)
    val title: TextStyle get() = avTextStyle(Tokens.title)
    val prose: TextStyle get() = avTextStyle(Tokens.prose)
    val proseInput: TextStyle get() = avTextStyle(Tokens.proseInput)
    val uiLarge: TextStyle get() = avTextStyle(Tokens.uiLarge)
    val uiBase: TextStyle get() = avTextStyle(Tokens.uiBase)
    val uiSmall: TextStyle get() = avTextStyle(Tokens.uiSmall)
    val eyebrow: TextStyle get() = avTextStyle(Tokens.eyebrow)
    val widgetBody: TextStyle get() = avTextStyle(Tokens.widgetBody)
    val widgetAttr: TextStyle get() = avTextStyle(Tokens.widgetAttr)
    val widgetLabel: TextStyle get() = avTextStyle(Tokens.widgetLabel)
}
