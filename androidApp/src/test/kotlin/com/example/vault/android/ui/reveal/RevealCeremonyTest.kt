package com.example.vault.android.ui.reveal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The choreography's rules, tested without a frame clock — which is the whole reason the machine
 * holds no timers of its own.
 */
class RevealCeremonyTest {

    private fun ceremony(count: Int = 3) = RevealCeremony(count)

    /** Nothing has moved and nothing is readable until the reader opens it. */
    @Test
    fun `it starts sealed, with no card`() {
        val reveal = ceremony()
        assertEquals(RevealPhase.SEALED, reveal.phase)
        assertEquals(-1, reveal.index)
        assertFalse(reveal.canAdvance)
    }

    /**
     * `DESIGN.md` §7 — the held pause is the first thing that happens and the longest single beat.
     * Breaking the seal must not put a card on screen.
     */
    @Test
    fun `breaking the seal starts the held pause and shows nothing`() {
        val reveal = ceremony()
        assertTrue(reveal.open())
        assertEquals(RevealPhase.HOLDING, reveal.phase)
        assertEquals(-1, reveal.index)
        assertFalse(reveal.canAdvance)
    }

    /** The caller records the opening exactly once, so a second tap must report nothing. */
    @Test
    fun `opening twice reports the opening once`() {
        val reveal = ceremony()
        assertTrue(reveal.open())
        assertFalse(reveal.open())
    }

    /** Nothing to read is still an occasion, not an error page. */
    @Test
    fun `an empty reveal settles rather than failing`() {
        val reveal = ceremony(count = 0)
        assertTrue(reveal.open())
        assertEquals(RevealPhase.SETTLED, reveal.phase)
    }

    @Test
    fun `the first card arrives when the pause is over, and not before`() {
        val reveal = ceremony()
        reveal.open()
        assertEquals(-1, reveal.index)
        reveal.heldPauseElapsed()
        assertEquals(RevealPhase.READING, reveal.phase)
        assertEquals(0, reveal.index)
    }

    /**
     * The beat gates the pace so the ceremony cannot be mashed through. An early tap is ignored
     * outright rather than queued — a tap that appears to do something later reads as broken.
     */
    @Test
    fun `a tap during the per-card beat is refused, not queued`() {
        val reveal = reading()
        assertTrue(reveal.settling)
        assertFalse(reveal.advance())
        assertEquals(0, reveal.index)

        reveal.beatElapsed(reveal.beat)
        assertTrue(reveal.canAdvance)
        assertTrue(reveal.advance())
        assertEquals(1, reveal.index)
    }

    /** A beat left over from the card before must not unlock the next tap early. */
    @Test
    fun `a stale beat does not unlock the next card`() {
        val reveal = reading()
        val firstBeat = reveal.beat
        reveal.beatElapsed(firstBeat)
        reveal.advance()

        reveal.beatElapsed(firstBeat)
        assertTrue(reveal.settling)
        assertFalse(reveal.canAdvance)
    }

    /** The one movement the reader does not drive: the stack settling into the vault. */
    @Test
    fun `advancing past the last card gathers the stack, then settles`() {
        val reveal = reading()
        repeat(2) {
            reveal.beatElapsed(reveal.beat)
            assertTrue(reveal.advance())
        }
        assertEquals(2, reveal.index)

        reveal.beatElapsed(reveal.beat)
        assertTrue(reveal.isLast)
        assertTrue(reveal.advance())
        assertEquals(RevealPhase.GATHERING, reveal.phase)

        reveal.gathered()
        assertEquals(RevealPhase.SETTLED, reveal.phase)
        assertFalse(reveal.settling)
    }

    /** Once it is over, nothing moves it again. */
    @Test
    fun `a settled reveal refuses to advance`() {
        val reveal = ceremony(count = 1)
        reveal.open()
        reveal.heldPauseElapsed()
        reveal.beatElapsed(reveal.beat)
        reveal.advance()
        reveal.gathered()

        assertFalse(reveal.advance())
        assertFalse(reveal.open())
        assertEquals(RevealPhase.SETTLED, reveal.phase)
    }

    /** The pile is on screen for exactly the two phases before a card exists. */
    @Test
    fun `the pile and the stack never overlap`() {
        for (phase in RevealPhase.entries) {
            assertFalse(
                phase.showsPile && phase.showsStack,
                "$phase cannot be both a pile and a stack",
            )
        }
        assertTrue(RevealPhase.SEALED.showsPile)
        assertTrue(RevealPhase.HOLDING.showsPile)
        // The stack stays on screen through SETTLED and dissolves, rather than being cut.
        assertTrue(RevealPhase.SETTLED.showsStack)
    }

    private fun reading(): RevealCeremony = ceremony().apply {
        open()
        heldPauseElapsed()
    }
}
