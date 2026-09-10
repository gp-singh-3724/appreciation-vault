package com.example.vault.android.ui.support

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvTextStyle
import com.example.vault.shared.design.generated.AvType
import com.example.vault.shared.model.LanguageTag

/**
 * The handful of primitives every screen is built from.
 *
 * Deliberately not Material. `DESIGN.md` §1.2: anything that draws attention to the container
 * subtracts from the product, and Material's components arrive with their own opinions about
 * elevation, ripple, shape and type that are all wrong here.
 */

/** Text. The only text function in the app; nothing hand-sizes or hand-colours a string. */
@Composable
fun VaultText(
    text: String,
    token: AvTextStyle,
    colour: Color,
    modifier: Modifier = Modifier,
    align: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    val base: TextStyle = style(token)
    BasicText(
        text = text,
        modifier = modifier,
        style = base.copy(color = colour, textAlign = align ?: base.textAlign),
        maxLines = maxLines,
    )
}

/**
 * Which message token a body gets, by the script it is written in.
 *
 * Each Indic script gets its **own** token — [AvType.messageIndic] for Devanagari,
 * [AvType.messageGurmukhi], [AvType.messageTamil] — authored in `shared/design/type.json` with
 * its own size and its own line-height multiplier, measured from that face's metrics. None of
 * them is derived from the Latin token, because the three scripts do not share a line box:
 * Devanagari stacks conjuncts, Gurmukhi sits between Latin and Devanagari, and Tamil is both the
 * tallest (cap 829/1000em) and the deepest (-443/1000em) of the four. `DESIGN.md` §4.1 is
 * explicit that a card sized against English clips Indic text.
 *
 * This closes the gap §4.1 named: `pa` and `ta` no longer fall through to a platform fallback
 * face mid-message. The faces themselves are bundled — see `androidApp/FONTS.md`.
 *
 * Matching is on the **language subtag only**, lower-cased, so `pa-IN` and `PA` route like `pa`.
 * A script subtag is not consulted: `pa-Arab` (Shahmukhi, written in Arabic script) would route
 * to Gurmukhi and render wrongly. That is a real limitation, and the honest place to fix it is
 * the contributor's language picker, which only ever emits bare `hi`/`pa`/`ta`/`en` today.
 */
fun messageToken(lang: LanguageTag): AvTextStyle =
    when (lang.value.lowercase().substringBefore('-')) {
        in DEVANAGARI_LANGUAGES -> AvType.messageIndic
        in GURMUKHI_LANGUAGES -> AvType.messageGurmukhi
        in TAMIL_LANGUAGES -> AvType.messageTamil
        else -> AvType.message
    }

private val DEVANAGARI_LANGUAGES = setOf("hi", "mr", "ne", "sa", "bho", "mai", "kok")

/** Punjabi. `pnb` (Western Punjabi) is deliberately absent: it is normally written in Shahmukhi. */
private val GURMUKHI_LANGUAGES = setOf("pa")

private val TAMIL_LANGUAGES = setOf("ta")

/**
 * A tap, with weight.
 *
 * No ripple: a ripple is a Material signature and it washes across the warm ground as a cold
 * grey. The press reads instead as the thing giving very slightly under the finger, on the
 * `microTap` spring — `DESIGN.md` §3, weight from motion.
 *
 * Under Reduce Motion the scale is dropped entirely rather than shortened; a 1.5% scale is not
 * an occasion worth preserving.
 */
@Composable
fun Modifier.pressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClickLabel: String? = null,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reducedMotion) 0.985f else 1f,
        animationSpec = tapSpring.composeRespecting(reducedMotion),
        label = "press",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = onClick,
        )
}

/**
 * The minimum a finger can reliably hit. A *minimum*, never a fixed height — a row that has to
 * grow for 200% type grows (`DESIGN.md` §11).
 */
val minimumTouchTarget: Dp = 48.dp

/** A hairline. Separation here comes from edge, not from contrast (`DESIGN.md` §3). */
@Composable
fun VaultRule(modifier: Modifier = Modifier, colour: Color = palette().edgeSubtle.c()) {
    Spacer(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(colour),
    )
}

@Composable
fun Gap(size: Float) {
    Spacer(Modifier.height(size.dp))
}

/**
 * How wide a card may get.
 *
 * `AvType.Measure` is authored in *characters* precisely so the measure grows with the reader's
 * text size instead of squeezing more, smaller lines into a fixed box. The clamp stops a very
 * large accessibility scale from pushing the card past the screen.
 */
@Composable
fun cardMaxWidth(available: Dp): Dp {
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.7f)
    val grown = (AvSpacing.Component.cardWidth * fontScale).dp
    return if (grown < available) grown else available
}

/**
 * A square-ish tap target that keeps its centre when its icon grows with the font scale.
 * Content-sized: [minimumTouchTarget] is the floor, not the height.
 */
@Composable
fun IconTapTarget(
    icon: VaultIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = palette().inkMuted.c(),
    enabled: Boolean = true,
    sizeSp: Float = 22f,
) {
    Box(
        modifier
            .sizeIn(minWidth = minimumTouchTarget, minHeight = minimumTouchTarget)
            .pressable(onClick = onClick, enabled = enabled)
            // The glyph clears its own semantics, so the description has to live here or the
            // control is announced as an unlabelled button.
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        VaultIconGlyph(icon = icon, tint = tint, sizeSp = sizeSp)
    }
}
