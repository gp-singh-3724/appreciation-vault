package com.example.vault.android.ui.support

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A photograph is decoded at the width it will be drawn at, not at the width it was taken at.
 *
 * `readPerson` used to decode every photo of a thread at up to 2048px, ARGB — 150–250MB for
 * twenty items, which is what `lmkd` kills a budget phone's app for. The sample size is the
 * whole of the arithmetic behind the fix: it must never hand the frame fewer pixels than it draws,
 * and it must never hand it four times more.
 */
class PhotoSampleSizeTest {

    @Test
    fun `a phone photo is sampled down to the card, never below it`() {
        // 4000 wide into an 855px frame: /4 gives 1000 (enough), /8 would give 500 (too few).
        assertEquals(4, photoSampleSize(4000, 3000, 855))
    }

    @Test
    fun `a photo already at card width is not sampled`() {
        assertEquals(1, photoSampleSize(800, 600, 855))
        assertEquals(1, photoSampleSize(1600, 1200, 855))
    }

    @Test
    fun `a tall screenshot is sampled by its long edge`() {
        // 1080x2400 into 855: /2 leaves 1200 on the long edge, still above the frame.
        assertEquals(2, photoSampleSize(1080, 2400, 855))
    }

    @Test
    fun `an absurd target does not divide by zero`() {
        assertEquals(1, photoSampleSize(0, 0, 0))
        assertTrue(photoSampleSize(4000, 3000, 0) >= 1)
    }
}
