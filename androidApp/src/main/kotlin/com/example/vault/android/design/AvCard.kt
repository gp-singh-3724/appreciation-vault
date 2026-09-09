package com.example.vault.android.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.vault.shared.design.generated.AvElevationLevel

/**
 * **The card.** The one material in this product, and the object every other surface is a
 * variation on.
 *
 * `DESIGN.md` §3 gives it four properties and forbids a fifth:
 *
 * | | |
 * | --- | --- |
 * | a warm surface | `palette.surface`, a half-step from the ground rather than a contrast step |
 * | a defined edge | one hairline of `palette.edge` — §3: an object reads through its edge |
 * | a tight soft shadow | the three-layer `card` level, not a 2011 drop shadow ([AvElevation]) |
 * | a top inner highlight | one hairline of white at 4.5%, the lip catching the light |
 * | **no texture** | no grain bitmap, no noise overlay, no faux material. Ever. |
 *
 * ## Content-sized, always
 *
 * There is no `height` parameter and there will not be one. `DESIGN.md` §11: *"200% text scaling
 * must not clip. This is where card metaphors break… Cards are content-sized from the first
 * commit. Retrofitting this means rewriting every layout."* Contributors skew old — grandparents
 * writing for grandchildren — so very large type is the core case, not an edge case. This
 * composable wraps its content's height and passes the caller's [modifier] through untouched, so
 * a caller that pins a height is doing so visibly, in its own file.
 *
 * Width is the caller's too: the measure is authored in *characters* (`AvType.Measure`) exactly
 * so it grows with the reader's text size rather than squeezing more, smaller lines into a fixed
 * box.
 *
 * ## No padding by default, and no chrome at all
 *
 * The artboards put a photo full-bleed against the card's top edge and pad only the text block
 * beneath it, so padding belongs to the content, not to the card. Pass [contentPadding] for the
 * common text-only case.
 *
 * And §3's last rule: **no affordance chrome on the card.** No buttons, no chevrons, no
 * overflow menus on the message itself. Actions live outside the object. Nothing in this file
 * is clickable and nothing in it should become clickable — a card that can be tapped is a card
 * that has started competing with the words on it.
 */
@Composable
fun AvCard(
    modifier: Modifier = Modifier,
    shape: Shape = AvShapes.card,
    elevation: AvElevationLevel = AvElevation.card,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = AvTheme.colours
    Column(
        modifier = modifier
            // Order is the whole trick — see the KDoc on Modifier.avElevation. Shadows behind
            // the fill; the inner lip in front of the fill and in front of the edge.
            .avElevation(elevation, shape)
            .clip(shape)
            .background(palette.surface.toColor(), shape)
            .border(AvCardDefaults.edgeWidth, palette.edge.toColor(), shape)
            .avInnerLight(elevation, shape)
            // No height modifier of any kind. A Column measures to its content, which is the
            // whole of DESIGN.md §11's requirement — a card that grows with 200% type instead
            // of clipping it. A caller that pins a height is doing so in its own file, visibly.
            .padding(contentPadding),
        content = content,
    )
}

object AvCardDefaults {
    /**
     * The card's edge.
     *
     * `1.dp` rather than a token because the token set does not author a border width — the
     * artboards all draw `1px` and there is no second value anywhere in the design. If a second
     * one is ever needed, it becomes a token in `shared/design/` first and arrives here through
     * the generator, like everything else.
     */
    val edgeWidth: Dp = 1.dp

    /** The padding the artboards put around a card's text block: 22 / 22 / 22 / 20. */
    val textPadding: PaddingValues = PaddingValues(
        start = AvSpace.Component.cardPaddingX,
        end = AvSpace.Component.cardPaddingX,
        top = AvSpace.Component.cardPaddingTop,
        bottom = AvSpace.Component.cardPaddingBottom,
    )
}

/**
 * A sunken surface: a list row, a field, a resource entry.
 *
 * Not a second material — the same object, pushed *into* the ground instead of standing on it.
 * `DESIGN.md` §3: one physical idea, everywhere. It carries `surfaceSunken` and the subtler
 * `edgeSubtle`, and it has no shadow at all, because a row is not lifted.
 *
 * Content-sized for the same reason [AvCard] is: [minHeight] is a floor for the finger, never a
 * height for the text.
 */
@Composable
fun AvRow(
    modifier: Modifier = Modifier,
    shape: Shape = AvShapes.row,
    contentPadding: PaddingValues = AvRowDefaults.contentPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = AvTheme.colours
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceSunken.toColor(), shape)
            .border(AvCardDefaults.edgeWidth, palette.edgeSubtle.toColor(), shape)
            .padding(contentPadding),
        content = content,
    )
}

object AvRowDefaults {
    val contentPadding: PaddingValues = PaddingValues(
        horizontal = AvSpace.Component.rowPaddingX,
        vertical = AvSpace.Component.rowPaddingY,
    )

    /** A floor for the finger. `sizeIn(minHeight = …)`, never `height(…)`. */
    val minHeight: Dp = AvSpace.Component.rowMinHeight
}
