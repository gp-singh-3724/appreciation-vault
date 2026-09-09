package com.example.vault.android.ui.reveal

/**
 * The card choreography, as pure functions of position. No Compose, no animation, no clock.
 *
 * `DESIGN.md` §3 — *"weight comes from motion, not texture."* Everything a card does to read as an
 * object is in here: how far it lifts as it leaves, how the ones underneath sit slightly lower and
 * slightly smaller, how the whole pile gathers at the end. There is no grain bitmap and no noise
 * overlay anywhere in this feature, on purpose.
 *
 * ## The numbers are the artboard's, and the web's
 *
 * Every constant below is read off `design/Main.dc.html` and matches
 * `web/src/lib/components/reveal` line for line — `-22%` departure lift, `-2.5°`, `0.032` of scale
 * per card of depth, `0.34` of opacity per card of depth, an 11dp stack offset that comes from
 * `AvSpacing.Component.stackOffsetY` rather than from a literal. `DESIGN.md` §2 chose identical
 * design on both platforms; that is only true if the geometry is identical, so this file exists to
 * be diffable against `choreography.ts`.
 *
 * They are geometry, not colour, type or spacing — none of which may ever be authored outside
 * the `shared/design` token sources.
 *
 * ## Why it is continuous
 *
 * The artboard computes each card from an integer index. Here the whole stack is driven by one
 * animation holding a **fractional** position, so a card is still in flight while the ones below
 * are already rising into its place. That is what `DESIGN.md` §6's *"cards move like paper being
 * moved, not like screens sliding"* actually requires: the stack has to move together.
 */

/** One card's position. Units the renderer can consume without inventing a second system. */
data class CardTransform(
    /** translationY as a share of the card's own height — the departure lift. */
    val liftFraction: Float,
    /** translationY in multiples of `AvSpacing.Component.stackOffsetY` — stack depth. */
    val stackOffsets: Float,
    val rotationDeg: Float,
    val scale: Float,
    val alpha: Float,
)

/** How many cards deep the stack stays visible. Beyond this a card is not drawn. */
const val VISIBLE_STACK_DEPTH: Int = 3

/** How far a read card lifts away, as a share of its own height. */
private const val DEPARTURE_LIFT = -0.22f
private const val DEPARTURE_ROTATE_DEG = -2.5f
private const val DEPARTURE_SCALE_DROP = 0.03f

/** Per card of depth, underneath the top one. */
private const val DEPTH_SCALE_DROP = 0.032f
private const val DEPTH_OPACITY_DROP = 0.34f

/**
 * The sealed and gathered pile sits tighter than the reading stack: three quarters of the same
 * spacing token rather than a second hardcoded number.
 */
private const val GATHERED_OFFSET_RATIO = 0.75f
private const val GATHERED_SCALE_DROP = 0.025f
private const val GATHERED_OPACITY_DROP = 0.3f

/** A hand-stacked pile is never square. Cycled by depth. */
private val GATHERED_ROTATIONS = floatArrayOf(0f, -1f, 1.6f, -0.6f)

private fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)

private fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

/**
 * Where a card sits while the reveal is being read.
 *
 * @param distance `cardIndex - position`. Negative: already read, on its way out. Zero: the card
 *   being read. Positive: still in the pile underneath.
 */
fun readingTransform(distance: Float): CardTransform {
    if (distance < 0f) {
        val t = clamp01(-distance)
        return CardTransform(
            liftFraction = DEPARTURE_LIFT * t,
            stackOffsets = 0f,
            rotationDeg = DEPARTURE_ROTATE_DEG * t,
            scale = 1f - DEPARTURE_SCALE_DROP * t,
            alpha = 1f - t,
        )
    }
    return CardTransform(
        liftFraction = 0f,
        stackOffsets = distance,
        rotationDeg = 0f,
        scale = (1f - DEPTH_SCALE_DROP * distance).coerceAtLeast(0f),
        alpha = if (distance <= VISIBLE_STACK_DEPTH - 1) {
            (1f - DEPTH_OPACITY_DROP * distance).coerceAtLeast(0f)
        } else {
            0f
        },
    )
}

/**
 * Where a card sits in a closed pile — the sealed state before anything is opened, and the shape
 * the stack gathers back into at the end.
 *
 * @param depth 0 is the top of the pile.
 */
fun gatheredTransform(depth: Int): CardTransform {
    val clamped = depth.coerceAtLeast(0)
    return CardTransform(
        liftFraction = 0f,
        stackOffsets = clamped * GATHERED_OFFSET_RATIO,
        rotationDeg = GATHERED_ROTATIONS[clamped % GATHERED_ROTATIONS.size],
        scale = (1f - GATHERED_SCALE_DROP * minOf(clamped, VISIBLE_STACK_DEPTH)).coerceAtLeast(0f),
        alpha = if (clamped < VISIBLE_STACK_DEPTH) {
            (1f - GATHERED_OPACITY_DROP * clamped).coerceAtLeast(0f)
        } else {
            0f
        },
    )
}

fun blendTransform(from: CardTransform, to: CardTransform, t: Float): CardTransform {
    val k = clamp01(t)
    return CardTransform(
        liftFraction = lerp(from.liftFraction, to.liftFraction, k),
        stackOffsets = lerp(from.stackOffsets, to.stackOffsets, k),
        rotationDeg = lerp(from.rotationDeg, to.rotationDeg, k),
        scale = lerp(from.scale, to.scale, k),
        alpha = lerp(from.alpha, to.alpha, k),
    )
}

/**
 * The reduced-motion variant. `DESIGN.md` §6 — *"a cross-fade with held timing, not a disabled
 * feature."*
 *
 * **Nothing translates, rotates or scales.** Not the card being read, and not the ones underneath
 * it: a depth card sliding up one place as the reader advances is still movement, and an
 * instantaneous jump is not an acceptable substitute for it either. Every message occupies the
 * same place and only opacity changes. The pile behind is still drawn — as motionless
 * silhouettes — so progress is still the physical thing §7 asks for.
 */
fun crossFadeTransform(distance: Float): CardTransform = CardTransform(
    liftFraction = 0f,
    stackOffsets = 0f,
    rotationDeg = 0f,
    scale = 1f,
    alpha = if (Math.round(distance) == 0) 1f else 0f,
)

/**
 * The whole stack, ready to render. Index 0 is the first message written.
 *
 * @param position the animation's current fractional position.
 * @param gather 0 → 1 as the stack settles into the vault at the end (`DESIGN.md` §7 — "the gift
 *   becoming the thing you keep").
 */
fun stackTransforms(
    count: Int,
    position: Float,
    gather: Float = 0f,
    crossFade: Boolean = false,
): List<CardTransform> {
    val gathered = clamp01(gather)
    return List(count) { index ->
        val distance = index - position
        when {
            // The gather is a movement, so the reduced variant has none of it.
            crossFade -> crossFadeTransform(distance)
            gathered > 0f ->
                blendTransform(readingTransform(distance), gatheredTransform(index), gathered)
            else -> readingTransform(distance)
        }
    }
}
