package com.example.vault.android.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The arithmetic behind the client-side compression.
 *
 * The decode itself needs `android.graphics` and so cannot run here; separating the decisions from
 * the decoder is what makes the decisions testable at all.
 */
class CompressionPlanTest {

    /** A 12-megapixel phone photo, which is the ordinary case rather than the extreme one. */
    @Test
    fun `a phone photo is brought under the long edge`() {
        val sample = CompressionPlan.sampleSize(4032, 3024)
        assertEquals(2, sample)
        assertTrue(CompressionPlan.sampledEdge(4032, sample) <= CompressionPlan.MAX_EDGE_PX)
    }

    /** Powers of two only: both decoders round anything else up, doubling the memory silently. */
    @Test
    fun `the sample size is always a power of two`() {
        for (width in listOf(1, 999, 2049, 4032, 8000, 12000)) {
            val sample = CompressionPlan.sampleSize(width, width)
            assertTrue(sample > 0 && (sample and (sample - 1)) == 0, "sample $sample for $width")
        }
    }

    @Test
    fun `an image already small enough is not resampled`() {
        assertEquals(1, CompressionPlan.sampleSize(1080, 1920))
        assertEquals(1, CompressionPlan.sampleSize(2048, 100))
    }

    /** A saved chat screenshot is tall and thin, and the long edge is the one that matters. */
    @Test
    fun `a tall screenshot is measured by its longest edge`() {
        val sample = CompressionPlan.sampleSize(1170, 8000)
        assertTrue(CompressionPlan.sampledEdge(8000, sample) <= CompressionPlan.MAX_EDGE_PX)
        assertEquals(sample, CompressionPlan.sampleSize(8000, 1170), "orientation cannot matter")
    }

    /** Bounds that could not be read must not become a division by zero. */
    @Test
    fun `unreadable bounds fall back to no resampling`() {
        assertEquals(1, CompressionPlan.sampleSize(0, 0))
        assertEquals(1, CompressionPlan.sampleSize(-1, -1))
    }

    /**
     * The ceiling is welded to the server's — `web/src/lib/server/schemas.ts` →
     * `MAX_MEDIA_BYTES = 12 * 1024 * 1024`, which is what R2 will accept a PUT for. Storing more
     * than that locally would guarantee an upload that can never succeed.
     */
    @Test
    fun `the ceiling is the server's own limit`() {
        assertEquals(12L * 1024 * 1024, CompressionPlan.CEILING_BYTES)
        assertTrue(CompressionPlan.storable(CompressionPlan.CEILING_BYTES.toInt()))
        assertFalse(CompressionPlan.storable(CompressionPlan.CEILING_BYTES.toInt() + 1))
        assertFalse(CompressionPlan.storable(0), "an empty encode is not a photo")
    }

    @Test
    fun `the target is well under the ceiling and the ladder descends`() {
        assertTrue(CompressionPlan.TARGET_BYTES < CompressionPlan.CEILING_BYTES)
        assertTrue(CompressionPlan.withinTarget(CompressionPlan.TARGET_BYTES.toInt()))
        assertFalse(CompressionPlan.withinTarget(CompressionPlan.TARGET_BYTES.toInt() + 1))
        assertEquals(
            CompressionPlan.QUALITY_LADDER.sortedDescending(),
            CompressionPlan.QUALITY_LADDER,
        )
        assertTrue(
            CompressionPlan.QUALITY_LADDER.all { it in 50..95 },
            "compression must not become art direction (DESIGN.md §10)",
        )
    }
}
