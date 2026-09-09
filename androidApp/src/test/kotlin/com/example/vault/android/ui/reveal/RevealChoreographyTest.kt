package com.example.vault.android.ui.reveal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The geometry, which is the half of the ceremony that has to match the web exactly.
 *
 * `DESIGN.md` §2 chose identical design on both platforms. That is only true if these numbers are
 * the same numbers, so the expectations below are read off `design/Main.dc.html` and
 * `web/src/lib/motion/choreography.ts` rather than off this implementation.
 */
class RevealChoreographyTest {

    private fun assertClose(expected: Float, actual: Float, label: String) {
        assertTrue(
            kotlin.math.abs(expected - actual) < 0.0005f,
            "$label: expected $expected, was $actual",
        )
    }

    @Test
    fun `the card being read sits exactly where the artboard puts it`() {
        val transform = readingTransform(0f)
        assertEquals(0f, transform.liftFraction)
        assertEquals(0f, transform.stackOffsets)
        assertEquals(0f, transform.rotationDeg)
        assertEquals(1f, transform.scale)
        assertEquals(1f, transform.alpha)
    }

    /** `translateY(-22%) rotate(-2.5deg) scale(.97); opacity:0` — the artboard's departure. */
    @Test
    fun `a read card lifts away by the artboard's own numbers`() {
        val gone = readingTransform(-1f)
        assertClose(-0.22f, gone.liftFraction, "lift")
        assertClose(-2.5f, gone.rotationDeg, "rotation")
        assertClose(0.97f, gone.scale, "scale")
        assertEquals(0f, gone.alpha)
    }

    /** Half way out: every property is half way there, because the stack moves continuously. */
    @Test
    fun `departure is continuous, not a switch`() {
        val half = readingTransform(-0.5f)
        assertClose(-0.11f, half.liftFraction, "lift")
        assertClose(0.5f, half.alpha, "alpha")
    }

    @Test
    fun `cards underneath sit lower, smaller and dimmer, one step per card`() {
        val first = readingTransform(1f)
        assertClose(1f, first.stackOffsets, "offset")
        assertClose(1f - 0.032f, first.scale, "scale")
        assertClose(1f - 0.34f, first.alpha, "alpha")

        val second = readingTransform(2f)
        assertClose(2f, second.stackOffsets, "offset")
        assertClose(1f - 0.064f, second.scale, "scale")
    }

    /** Past the visible depth a card is not drawn at all. Three deep is a pile; ten is a mess. */
    @Test
    fun `the pile stops being drawn at the visible depth`() {
        assertEquals(0f, readingTransform(VISIBLE_STACK_DEPTH.toFloat()).alpha)
        assertTrue(readingTransform((VISIBLE_STACK_DEPTH - 1).toFloat()).alpha > 0f)
    }

    /** A hand-stacked pile is never square. */
    @Test
    fun `the sealed pile is offset and rotated, top card square on`() {
        val top = gatheredTransform(0)
        assertEquals(0f, top.stackOffsets)
        assertEquals(0f, top.rotationDeg)
        assertEquals(1f, top.alpha)

        val under = gatheredTransform(1)
        assertClose(0.75f, under.stackOffsets, "gathered offset")
        assertTrue(under.rotationDeg != 0f, "a pile card is not square on")
        assertTrue(under.alpha < top.alpha)
    }

    /**
     * `DESIGN.md` §6 — the reduced variant is a cross-fade with held timing. **Nothing** may
     * translate, rotate or scale: not the card being read, and not the ones underneath it.
     */
    @Test
    fun `the reduced variant moves nothing at all`() {
        for (distance in listOf(-2f, -1f, -0.5f, 0f, 0.4f, 1f, 3f)) {
            val transform = crossFadeTransform(distance)
            assertEquals(0f, transform.liftFraction, "lift at $distance")
            assertEquals(0f, transform.stackOffsets, "offset at $distance")
            assertEquals(0f, transform.rotationDeg, "rotation at $distance")
            assertEquals(1f, transform.scale, "scale at $distance")
        }
        assertEquals(1f, crossFadeTransform(0f).alpha)
        assertEquals(0f, crossFadeTransform(1f).alpha)
    }

    @Test
    fun `the whole stack is one continuous function of position`() {
        val transforms = stackTransforms(count = 4, position = 1.5f)
        assertEquals(4, transforms.size)
        // Index 1 is half gone; index 2 is half way into the reading position.
        assertTrue(transforms[1].alpha < 1f && transforms[1].liftFraction < 0f)
        assertClose(0.5f, transforms[2].stackOffsets, "the card rising into place")
    }

    /** The gather is a movement, so the reduced variant has none of it. */
    @Test
    fun `gathering blends toward the pile, and never under reduce motion`() {
        val mid = stackTransforms(count = 3, position = 2f, gather = 1f)
        // Fully gathered: every card is where `gatheredTransform` says it is.
        for (index in 0 until 3) {
            assertClose(
                gatheredTransform(index).stackOffsets,
                mid[index].stackOffsets,
                "gathered offset $index",
            )
        }

        val reduced = stackTransforms(count = 3, position = 2f, gather = 1f, crossFade = true)
        assertTrue(reduced.all { it.stackOffsets == 0f && it.scale == 1f })
    }
}
