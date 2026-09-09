package com.example.vault.android.ui.support

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp

/**
 * The artboards' line icons, drawn rather than imported.
 *
 * Four reasons they are hand-drawn: they are the exact paths in the `design/` artboards; a Material
 * icon set would drag Material's visual language into a product that is deliberately not
 * Material; a drawn stroke stays hairline-crisp at any size; and the whole set is under a
 * hundred lines, so it costs less than the dependency would.
 *
 * Every icon in this app is decorative — it repeats a label that is already there in words. So
 * [VaultIcon] clears its own semantics and the *row* carries the description. A TalkBack user
 * hearing "picture, Add a photo" has been told the same thing twice.
 */
enum class VaultIcon {
    PHOTO,
    SAVED_MESSAGE,
    NOTE,
    MILESTONE,
    CHEVRON_LEFT,
    CHEVRON_RIGHT,
    CLOSE,
    PLUS,
    PEOPLE,
    PHONE,
    SPEECH,
    LINK,
}

/**
 * Icons are sized in **sp**, not dp, so they grow with the reader's text size. A 22dp icon beside
 * 200%-scaled type looks like a mistake, and contributors skew old (`DESIGN.md` §11).
 */
@Composable
fun iconSize(sp: Float = 22f): Dp = with(LocalDensity.current) { sp.sp.toDp() }

@Composable
fun VaultIconGlyph(
    icon: VaultIcon,
    tint: Color,
    modifier: Modifier = Modifier,
    sizeSp: Float = 22f,
) {
    val side = iconSize(sizeSp)
    Canvas(
        modifier
            .size(side)
            .clearAndSetSemantics { },
    ) {
        val unit = size.minDimension / VIEWPORT
        scale(scaleX = unit, scaleY = unit, pivot = Offset.Zero) {
            drawIcon(icon, tint)
        }
    }
}

private const val VIEWPORT = 24f
private const val STROKE = 1.5f

private fun DrawScope.drawIcon(icon: VaultIcon, tint: Color) {
    val path = Path()
    when (icon) {
        VaultIcon.PHOTO -> {
            path.roundRect(3f, 5f, 18f, 14f, 2f)
            path.moveTo(3f, 15f); path.lineTo(8f, 11f); path.lineTo(12f, 14f)
            path.lineTo(15f, 12f); path.lineTo(21f, 16f)
            path.dot(9f, 9.5f, 1.2f)
        }
        VaultIcon.SAVED_MESSAGE -> {
            path.moveTo(4f, 4f); path.lineTo(20f, 4f); path.lineTo(20f, 16f)
            path.lineTo(8f, 16f); path.lineTo(4f, 20f); path.close()
            path.moveTo(8f, 9f); path.lineTo(16f, 9f)
            path.moveTo(8f, 12.5f); path.lineTo(13f, 12.5f)
        }
        VaultIcon.NOTE -> {
            path.roundRect(4f, 3f, 16f, 18f, 2f)
            path.moveTo(8f, 8f); path.lineTo(16f, 8f)
            path.moveTo(8f, 12f); path.lineTo(16f, 12f)
            path.moveTo(8f, 16f); path.lineTo(13f, 16f)
        }
        // A flag on a staff. This one is a **constitutional** path, not a stylistic one.
        //
        // What it replaced was three stepped bars standing on a baseline — a bar chart, drawn
        // beside the words "Note something you did / Something you were proud of". `DESIGN.md`
        // §13 puts counters, streaks and badges first on the list of things that destroy this
        // product: a number turns love into a score. The copy is scrupulous about it (`VaultCopy`
        // contains no numerals at all, and `Voices.position` says "The only one" rather than
        // "1 of 4"), which made the one measuring glyph in the set louder, not quieter.
        //
        // A flag marks a day; it does not measure one. Nothing here repeats, and nothing rests on
        // an axis, so there is no series for the eye to read a quantity out of.
        //
        // NOTE: `design/Empty.dc.html` and `design/AddYourOwn.dc.html` still carry the old chart
        // glyph (`M4 20h16 · M6 16V9 M12 16V5 M18 16v-4`). The artboards are outside this
        // module; they need the same correction, or the file header's claim that these paths are
        // the artboards' paths stops being true for this icon.
        VaultIcon.MILESTONE -> {
            // The staff, full height, and the banner hanging from its top with a swallowtail fly.
            path.moveTo(6f, 21f); path.lineTo(6f, 3.5f)
            path.moveTo(6f, 4.5f); path.lineTo(19f, 4.5f); path.lineTo(16.2f, 9f)
            path.lineTo(19f, 13.5f); path.lineTo(6f, 13.5f)
        }
        VaultIcon.CHEVRON_LEFT -> {
            path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f)
        }
        VaultIcon.CHEVRON_RIGHT -> {
            path.moveTo(9f, 5f); path.lineTo(16f, 12f); path.lineTo(9f, 19f)
        }
        VaultIcon.CLOSE -> {
            path.moveTo(6f, 6f); path.lineTo(18f, 18f)
            path.moveTo(18f, 6f); path.lineTo(6f, 18f)
        }
        VaultIcon.PLUS -> {
            path.moveTo(12f, 5f); path.lineTo(12f, 19f)
            path.moveTo(5f, 12f); path.lineTo(19f, 12f)
        }
        VaultIcon.PEOPLE -> {
            path.dot(9f, 8f, 3.2f)
            path.moveTo(3.5f, 19f)
            path.cubicTo(4.6f, 15.4f, 6.6f, 13.6f, 9f, 13.6f)
            path.cubicTo(11.4f, 13.6f, 13.4f, 15.4f, 14.5f, 19f)
            path.moveTo(16f, 6.2f)
            path.cubicTo(18.1f, 6.9f, 18.9f, 9.4f, 17.6f, 11.1f)
            path.moveTo(16.6f, 13.9f)
            path.cubicTo(18.5f, 14.6f, 19.8f, 16.3f, 20.5f, 19f)
        }
        VaultIcon.PHONE -> {
            path.moveTo(6.5f, 3.5f); path.lineTo(9.5f, 3.5f); path.lineTo(11f, 8f)
            path.lineTo(8.8f, 9.6f)
            path.cubicTo(9.9f, 12.4f, 11.6f, 14.1f, 14.4f, 15.2f)
            path.lineTo(16f, 13f); path.lineTo(20.5f, 14.5f); path.lineTo(20.5f, 17.5f)
            path.cubicTo(20.5f, 19.4f, 19f, 20.7f, 17.2f, 20.4f)
            path.cubicTo(10.2f, 19.4f, 4.6f, 13.8f, 3.6f, 6.8f)
            path.cubicTo(3.3f, 5f, 4.6f, 3.5f, 6.5f, 3.5f)
            path.close()
        }
        VaultIcon.SPEECH -> {
            path.moveTo(4f, 5f); path.lineTo(20f, 5f); path.lineTo(20f, 15f)
            path.lineTo(9f, 15f); path.lineTo(5f, 19f); path.lineTo(5f, 15f)
            path.lineTo(4f, 15f); path.close()
        }
        VaultIcon.LINK -> {
            path.moveTo(10.5f, 13.5f)
            path.cubicTo(12f, 15f, 14.4f, 15f, 15.9f, 13.5f)
            path.lineTo(18.6f, 10.8f)
            path.cubicTo(20.1f, 9.3f, 20.1f, 6.9f, 18.6f, 5.4f)
            path.cubicTo(17.1f, 3.9f, 14.7f, 3.9f, 13.2f, 5.4f)
            path.lineTo(12f, 6.6f)
            path.moveTo(13.5f, 10.5f)
            path.cubicTo(12f, 9f, 9.6f, 9f, 8.1f, 10.5f)
            path.lineTo(5.4f, 13.2f)
            path.cubicTo(3.9f, 14.7f, 3.9f, 17.1f, 5.4f, 18.6f)
            path.cubicTo(6.9f, 20.1f, 9.3f, 20.1f, 10.8f, 18.6f)
            path.lineTo(12f, 17.4f)
        }
    }
    drawPath(
        path = path,
        color = tint,
        style = Stroke(width = STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun Path.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
    addRoundRect(
        RoundRect(
            rect = Rect(x, y, x + w, y + h),
            topLeft = CornerRadius(r, r),
            topRight = CornerRadius(r, r),
            bottomRight = CornerRadius(r, r),
            bottomLeft = CornerRadius(r, r),
        ),
    )
}

/** A small circle, as two half-arcs — the lens dot on the photo icon, a head on the people icon. */
private fun Path.dot(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(Rect(cx - r, cy - r, cx + r, cy + r), 180f, 180f, false)
    arcTo(Rect(cx - r, cy - r, cx + r, cy + r), 0f, 180f, false)
    close()
}
