package com.example.vault.android.ui.reveal

import com.example.vault.shared.design.generated.AvCeremony
import com.example.vault.shared.design.generated.AvCeremonyIntensity
import com.example.vault.shared.design.generated.AvMotion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Intensity is a token, not a hardcoded flow (`DESIGN.md` §7.1). These tests assert that the plan
 * *reads* the tokens rather than restating them — every expectation below is compared against
 * `AvCeremony` / `AvMotion` themselves, so a change in `shared/design/ceremony.json` moves the
 * ceremony and this file agrees with it automatically.
 */
class RevealPlanTest {

    @Test
    fun `the occasion decides the intensity, and the tokens decide the occasion`() {
        assertEquals(
            AvCeremony.forOccasion.getValue("birthday"),
            RevealPlan.forOccasion("birthday", reduceMotion = false).intensity,
        )
        assertEquals(
            AvCeremony.forOccasion.getValue("hardTime"),
            RevealPlan.forOccasion("hardTime", reduceMotion = false).intensity,
        )
    }

    /** A reveal with no ceremony is a bug that reads as a shrug, so an unknown occasion is not one. */
    @Test
    fun `an occasion this build has never heard of still gets a ceremony`() {
        val plan = RevealPlan.forOccasion("wedding-anniversary", reduceMotion = false)
        assertEquals(AvCeremony.default, plan.intensity)
        assertTrue(plan.heldPauseMs > 0)
    }

    /** The ceremony happens once. A re-read of an opened vault gets the `revisit` intensity. */
    @Test
    fun `re-opening a reveal drops to the revisit intensity`() {
        val plan = RevealPlan.forOccasion("birthday", reduceMotion = false, alreadyOpened = true)
        assertEquals(AvCeremony.forOccasion.getValue("revisit"), plan.intensity)
        assertEquals(0, plan.heldPauseMs)
    }

    @Test
    fun `full ceremony takes its timings and both springs off the tokens`() {
        val spec = AvCeremony.spec(AvCeremonyIntensity.FULL)
        val plan = RevealPlan.forIntensity(AvCeremonyIntensity.FULL, reduceMotion = false)

        assertEquals(spec.heldPauseMs, plan.heldPauseMs)
        assertEquals(spec.perCardPauseMs, plan.perCardPauseMs)
        assertEquals(spec.entrySpring, plan.entry)
        assertEquals(spec.settleSpring, plan.settle)
        assertFalse(plan.crossFade)
    }

    /**
     * `DESIGN.md` §6: the reduced variant is "a cross-fade with held timing, not a disabled
     * feature". The held pause is the entire remaining ceremony, so it is never shortened.
     */
    @Test
    fun `reduce motion keeps the held pause and replaces only the movement`() {
        val full = RevealPlan.forIntensity(AvCeremonyIntensity.FULL, reduceMotion = false)
        val reduced = RevealPlan.forIntensity(AvCeremonyIntensity.FULL, reduceMotion = true)

        assertTrue(reduced.crossFade)
        assertTrue(reduced.heldPauseMs >= full.heldPauseMs)
        assertEquals(AvMotion.Reduced.crossFadeMs, reduced.crossFadeMs)
        assertTrue(reduced.perCardPauseMs > 0, "the beat between cards survives")
    }

    /**
     * Haptics are not suppressed by Reduce Motion: that setting is about things moving on screen,
     * and a haptic is the one channel that still marks the settle for a reader who turned the
     * motion off.
     */
    @Test
    fun `haptics survive reduce motion, and stop only where the tokens say so`() {
        assertTrue(RevealPlan.forIntensity(AvCeremonyIntensity.FULL, reduceMotion = true).haptics)
        assertTrue(RevealPlan.forIntensity(AvCeremonyIntensity.GENTLE, reduceMotion = false).haptics)
        assertFalse(RevealPlan.forIntensity(AvCeremonyIntensity.NONE, reduceMotion = false).haptics)
    }

    /**
     * `soundOptIn` is a **ceiling**, not a setting: only the intensity the tokens permit may even
     * offer the control, and sound is still off by default there. A reveal for someone going
     * through a hard time does not get to make a noise.
     */
    @Test
    fun `sound is offered only where the tokens allow it`() {
        for (intensity in AvCeremonyIntensity.entries) {
            assertEquals(
                AvCeremony.spec(intensity).soundOptIn,
                RevealPlan.forIntensity(intensity, reduceMotion = false).soundOffered,
                "sound ceiling for $intensity",
            )
        }
        assertFalse(RevealPlan.forIntensity(AvCeremonyIntensity.GENTLE, false).soundOffered)
    }

    /** Progress is the physical stack at every intensity. There is no bar and no count anywhere. */
    @Test
    fun `the stack is the progress indicator at every intensity`() {
        for (intensity in AvCeremonyIntensity.entries) {
            assertTrue(RevealPlan.forIntensity(intensity, reduceMotion = false).stackVisible)
        }
    }

    /** At `none` there is nothing to anticipate a second time, so the pause stays gone. */
    @Test
    fun `reduce motion does not invent a pause where the tokens removed one`() {
        val plan = RevealPlan.forIntensity(AvCeremonyIntensity.NONE, reduceMotion = true)
        assertEquals(0, plan.heldPauseMs)
    }
}
