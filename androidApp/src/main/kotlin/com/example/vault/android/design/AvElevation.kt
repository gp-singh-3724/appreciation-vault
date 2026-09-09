package com.example.vault.android.design

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.example.vault.shared.design.generated.AvElevation as Tokens
import com.example.vault.shared.design.generated.AvElevationLevel
import com.example.vault.shared.design.generated.AvShadowKind
import com.example.vault.shared.design.generated.AvShadowLayer

/**
 * Elevation, as the tokens actually author it.
 *
 * `DESIGN.md` §3: *"a card reads as an object through a soft, tight shadow and a defined edge —
 * not a 2011 drop shadow."* The generated levels say that in numbers — each is a stack of three
 * layers, not one:
 *
 * ```
 * card = 0 1 2  0 rgba(0,0,0,.55)   ← contact. Tight and dark, right under the edge.
 *        0 18 40 -16 rgba(0,0,0,.85) ← the room. Wide, far below, pulled IN by 16dp of
 *                                       negative spread so it never haloes the card.
 *   inset 0 1 0  0 rgba(255,255,255,.045) ← the top lip catching the light.
 * ```
 *
 * Compose's `Modifier.shadow(elevation)` cannot express any of that. It draws one platform
 * shadow with no spread and no inner layer, so the negative spread — the thing that keeps the
 * wide layer from reading as a 2011 glow — is simply lost. Hence [avElevation], which walks the
 * token's layers and emits each as an `androidx.compose.ui.draw.dropShadow` /
 * `innerShadow` with the offset, blur and spread the token asked for.
 *
 * ## Order matters
 *
 * Modifiers apply outside-in, so the layers are attached in token order and the inner highlight,
 * which is last in every level, lands on top of the drop shadows and inside the shape. That is
 * the CSS order too, and it is why the highlight reads as a lit edge rather than a border.
 *
 * ## Blur units
 *
 * The token's `blurDp` is a CSS-style blur radius, because `shared/design/elevation.json` is the
 * one authored artefact and the web consumes it directly. Compose's `Shadow.radius` is likewise
 * a blur radius in `Dp`, so it is passed through unconverted. The two rasterisers differ by a
 * few percent of sigma; at 40dp of blur under a card that is invisible, and inventing a
 * conversion factor here would be exactly the kind of per-platform drift `DESIGN.md` §12 sets
 * out to prevent.
 *
 * ## What this is NOT
 *
 * It is not texture. There are no grain bitmaps, no noise overlays and no material photography
 * anywhere in this app (`DESIGN.md` §3, §13). The card feels like an object because it *moves*
 * like one — see [AvMotion]. The shadow only tells you it is sitting above something.
 *
 * ## One honest gap, flagged rather than papered over
 *
 * `shared/design/elevation.json` authors a single set of layers for both modes, and their
 * colours are pure black at high alpha — tuned for the dim warm room of the dark palette. On the
 * light ground the same stack reads heavier than `DESIGN.md` §3's "restrained" asks for. The fix
 * is a second authored set in the token source, next to the light palette, with the same
 * build-time key-parity gate the colours get. It is emphatically **not** to soften the alpha
 * here: §12's second gate forbids colour maths in the generator precisely so that nobody
 * reintroduces it downstream, and a per-platform fudge would put the Android app and the web app
 * on different shadows within a release.
 */

/** A generated shadow layer as a Compose [Shadow]. */
private fun AvShadowLayer.toShadow(): Shadow = Shadow(
    radius = blurDp.dp,
    color = colour.toColor(),
    spread = spreadDp.dp,
    offset = DpOffset(xDp.dp, yDp.dp),
)

/**
 * The level's DROP layers. Goes **before** the surface's own fill in the modifier chain.
 *
 * ```
 * Modifier
 *     .avElevation(AvElevation.card, AvShapes.card)   // ← behind
 *     .clip(shape)
 *     .background(surface)
 *     .border(hairline, edge, shape)
 *     .avInnerLight(AvElevation.card, AvShapes.card)  // ← in front
 * ```
 *
 * Modifiers draw in chain order, so the two halves of a level cannot be applied in one call: a
 * fill declared after an inner shadow paints straight over it. Splitting them is what makes the
 * chain above read the way the CSS in the artboards does — shadow, background, border, inset.
 *
 * The shape must be the same one the surface is clipped and filled with, or the shadow
 * silhouettes something the eye cannot see.
 */
fun Modifier.avElevation(level: AvElevationLevel, shape: Shape): Modifier =
    level.layers.filter { it.kind == AvShadowKind.DROP }
        .fold(this) { modifier, layer -> modifier.dropShadow(shape, layer.toShadow()) }

/**
 * The level's INNER layers — in practice the single 1dp lip along the top edge that catches the
 * light. Goes **after** the fill; see [avElevation].
 *
 * This is the whole of the card's "material". It is one hairline of `rgba(255,255,255,.045)`,
 * and it is doing the job that a paper-grain bitmap would do in a design that had not read
 * `DESIGN.md` §3.
 */
fun Modifier.avInnerLight(level: AvElevationLevel, shape: Shape): Modifier =
    level.layers.filter { it.kind == AvShadowKind.INNER }
        .fold(this) { modifier, layer -> modifier.innerShadow(shape, layer.toShadow()) }

/**
 * The four authored levels.
 *
 * There are exactly four and there is no `elevation(n: Dp)` escape hatch, deliberately: a
 * continuous elevation scale is how a design system acquires a fifth, sixth and seventh shadow
 * that nobody authored.
 */
object AvElevation {
    /** Flat against the ground. The widget uses this — Glance renders no shadow at all (§9). */
    val none: AvElevationLevel = Tokens.none

    /** A card at rest. */
    val card: AvElevationLevel = Tokens.card

    /** A card that has been picked up: the top of the reveal stack, a sheet. */
    val lifted: AvElevationLevel = Tokens.lifted

    /**
     * The home-screen widget's level. It exists so the phone app and the widget are authored
     * from the same token, but note `DESIGN.md` §9: Glance renders none of these layers, and the
     * widget has to survive on edge and type alone. If it only works with the shadow, it does
     * not work where it matters most.
     */
    val widget: AvElevationLevel = Tokens.widget
}
