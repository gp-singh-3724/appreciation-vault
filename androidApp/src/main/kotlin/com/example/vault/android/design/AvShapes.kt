package com.example.vault.android.design

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.vault.shared.design.generated.AvRadius
import com.example.vault.shared.design.generated.AvSpacing

/**
 * Corner radii and the handful of spacing values that are structural rather than local, both
 * read from the generated tokens.
 *
 * Everything here is a `Dp`, and **nothing here is a height.** `DESIGN.md` §11 makes that
 * explicit: a fixed-height card with scaled text overflows, contributors skew old, and 200% type
 * is the core case rather than an edge one. Where the tokens name a `rowMinHeight` or a
 * `controlHeight`, it is a *floor* — `sizeIn(minHeight = …)`, never `height(…)`.
 */
object AvShapes {
    /** The one material (`DESIGN.md` §3). Everything a message lives in uses this. */
    val card: CornerBasedShape = RoundedCornerShape(AvRadius.card.dp)

    /** The widget's own corner — larger, because it sits against the launcher's own grid. */
    val widget: CornerBasedShape = RoundedCornerShape(AvRadius.widget.dp)

    /** A list row: the seeding choices on the empty state, the four types on Add your own. */
    val row: CornerBasedShape = RoundedCornerShape(AvRadius.row.dp)

    /** A text field. */
    val input: CornerBasedShape = RoundedCornerShape(AvRadius.input.dp)

    /** A capsule control — "Open", on the reveal. */
    val pill: CornerBasedShape = RoundedCornerShape(AvRadius.pill.dp)

    /** A person's avatar. */
    val avatar: CornerBasedShape = RoundedCornerShape(AvRadius.avatar.dp)

    /** One tick in the reveal's physical stack. Not a progress bar and not a count (§7). */
    val mark: CornerBasedShape = RoundedCornerShape(AvRadius.mark.dp)

    /**
     * A photo is square-cornered on purpose: `AvRadius.photo` is 0. `DESIGN.md` §10 — every
     * photo here is a real one off a real phone, and rounding it is art direction applied to
     * someone's actual memory. The card's own clip is what shapes its top corners.
     */
    val photo: Shape = if (AvRadius.photo == 0f) RectangleShape else RoundedCornerShape(AvRadius.photo.dp)
}

/** Spacing, in `Dp`, straight off the generated scale. No literal margins anywhere else. */
object AvSpace {
    val xxs: Dp = AvSpacing.Scale.xxs.dp
    val xs: Dp = AvSpacing.Scale.xs.dp
    val sm: Dp = AvSpacing.Scale.sm.dp
    val base: Dp = AvSpacing.Scale.base.dp
    val md: Dp = AvSpacing.Scale.md.dp
    val lg: Dp = AvSpacing.Scale.lg.dp
    val xl: Dp = AvSpacing.Scale.xl.dp
    val xxl: Dp = AvSpacing.Scale.xxl.dp
    val xxxl: Dp = AvSpacing.Scale.xxxl.dp

    /** Per-component values. Padding and gaps only — read the note on [AvShapes] about heights. */
    object Component {
        val screenPaddingX: Dp = AvSpacing.Component.screenPaddingX.dp
        val screenPaddingTop: Dp = AvSpacing.Component.screenPaddingTop.dp
        val screenPaddingBottom: Dp = AvSpacing.Component.screenPaddingBottom.dp
        val cardPaddingX: Dp = AvSpacing.Component.cardPaddingX.dp
        val cardPaddingTop: Dp = AvSpacing.Component.cardPaddingTop.dp
        val cardPaddingBottom: Dp = AvSpacing.Component.cardPaddingBottom.dp
        val cardGutterX: Dp = AvSpacing.Component.cardGutterX.dp

        /**
         * The card's width at 100% text scale — a *preferred* width, and the only sensible
         * reading of the token given §11. Grow it with the font scale and clamp it to the
         * available width; never treat it as fixed.
         */
        val cardWidth: Dp = AvSpacing.Component.cardWidth.dp

        val rowPaddingX: Dp = AvSpacing.Component.rowPaddingX.dp
        val rowPaddingY: Dp = AvSpacing.Component.rowPaddingY.dp
        val rowGap: Dp = AvSpacing.Component.rowGap.dp

        /** A FLOOR. `sizeIn(minHeight = rowMinHeight)`, never `height(rowMinHeight)`. */
        val rowMinHeight: Dp = AvSpacing.Component.rowMinHeight.dp

        val attributionGapY: Dp = AvSpacing.Component.attributionGapY.dp
        val stackOffsetY: Dp = AvSpacing.Component.stackOffsetY.dp
        val markGap: Dp = AvSpacing.Component.markGap.dp
        val markWidth: Dp = AvSpacing.Component.markWidth.dp

        /** A FLOOR, as above. */
        val controlHeight: Dp = AvSpacing.Component.controlHeight.dp

        val widgetPaddingX: Dp = AvSpacing.Component.widgetPaddingX.dp
        val widgetPaddingY: Dp = AvSpacing.Component.widgetPaddingY.dp
    }

    /**
     * The minimum a finger can reliably hit, per the Android accessibility guidance. Not a token
     * — it is a platform constant, and one of `DESIGN.md` §2's invisible carve-outs in spirit:
     * muscle memory, not aesthetics.
     */
    val minimumTouchTarget: Dp = 48.dp
}
