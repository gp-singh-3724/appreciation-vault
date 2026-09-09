package com.example.vault.android.ui.reveal

import com.example.vault.shared.design.generated.AvCeremony
import com.example.vault.shared.design.generated.AvCeremonyIntensity
import com.example.vault.shared.design.generated.AvCeremonySpec
import com.example.vault.shared.design.generated.AvMotion
import com.example.vault.shared.design.generated.AvSpring

/**
 * Everything the reveal needs to know about how it should move, resolved from the tokens in one
 * place.
 *
 * `DESIGN.md` §7.1 — *"Ceremony intensity is a token, not a hardcoded flow: `ceremony.intensity =
 * full | gentle | none`. Birthday is full, which covers all of v1. But Stage 2 adds 'someone going
 * through a hard time', and celebratory choreography lands badly there."*
 *
 * So **nothing in this package asks whether something is a birthday.** It asks for a plan and
 * follows it. Adding the hard-time occasion is a row in `shared/design/ceremony.json`; not one
 * line under `ui/reveal` changes.
 *
 * Reduce Motion resolves into the *same* plan object rather than branching around it, so there is
 * no path where the reduced variant is a forgotten afterthought: it is a plan with
 * [crossFade] set and the held timing preserved (`DESIGN.md` §6 — "a cross-fade with held timing,
 * not a disabled feature"). This mirrors `web/src/lib/motion/ceremony.ts`, deliberately.
 */
data class RevealPlan(
    val intensity: AvCeremonyIntensity,
    /** The beat before anything happens. Anticipation is most of the ceremony. */
    val heldPauseMs: Int,
    /**
     * The minimum beat between one card and the next. It gates how fast the reveal can be
     * advanced; it is never a delay bolted onto the reader's tap, because a tap that appears to do
     * nothing reads as a broken screen.
     */
    val perCardPauseMs: Int,
    /** A card arriving. Over-damped: weighted and calm, never bouncy (`DESIGN.md` §6). */
    val entry: AvSpring,
    /** The stack settling into the vault at the end. */
    val settle: AvSpring,
    /** True when the ceremony asks for a soft impact as each card comes to rest. */
    val haptics: Boolean,
    /**
     * Whether the sound control is offered at all. A **ceiling, not a setting** — sound is off by
     * default at every intensity, because a reveal may be opened on a train (`DESIGN.md` §7).
     */
    val soundOffered: Boolean,
    /** True when this plan cross-fades in place instead of moving. */
    val crossFade: Boolean,
    /** How long that cross-fade takes, when it is the one in use. */
    val crossFadeMs: Int,
) {
    /** The stack is the progress indicator at every intensity. There is no bar and no count. */
    val stackVisible: Boolean get() = AvCeremony.spec(intensity).stackVisible

    companion object {

        /** `ceremony.json` → `intensities.*.haptic`. The generator emits it as a string. */
        private const val HAPTIC_ON_SETTLE = "softImpactOnSettle"

        /**
         * The plan for an occasion.
         *
         * @param occasion `collection.occasion` — `birthday`, `hardTime`, `anytime`. The mapping
         *   to an intensity lives in the tokens, and an occasion this build has never heard of
         *   falls to the token default rather than to no ceremony: a reveal with no ceremony is a
         *   bug that reads as a shrug.
         * @param alreadyOpened the ceremony happens once (`occasions.revisit`).
         */
        fun forOccasion(
            occasion: String,
            reduceMotion: Boolean,
            alreadyOpened: Boolean = false,
        ): RevealPlan = forIntensity(
            intensity = intensityFor(if (alreadyOpened) REVISIT else occasion),
            reduceMotion = reduceMotion,
        )

        fun forIntensity(intensity: AvCeremonyIntensity, reduceMotion: Boolean): RevealPlan {
            val spec: AvCeremonySpec = AvCeremony.spec(intensity)
            return RevealPlan(
                intensity = intensity,
                heldPauseMs = heldPause(spec, intensity, reduceMotion),
                // Under Reduce Motion the per-card beat is the cross-fade's own length, so the
                // rhythm survives without the reader waiting on a movement that never happens.
                perCardPauseMs = if (reduceMotion) {
                    minOf(spec.perCardPauseMs, AvMotion.Reduced.crossFadeMs)
                } else {
                    spec.perCardPauseMs
                },
                entry = spec.entrySpring,
                settle = spec.settleSpring,
                // NOT suppressed under Reduce Motion. That setting is about vestibular symptoms
                // from things moving on screen; a haptic is the one channel that still marks the
                // settle for a reader who has turned the motion off, and §6 asks the reduced
                // variant to still feel like an occasion.
                haptics = spec.haptic == HAPTIC_ON_SETTLE,
                soundOffered = spec.soundOptIn,
                crossFade = reduceMotion,
                crossFadeMs = AvMotion.Reduced.crossFadeMs,
            )
        }

        /**
         * `DESIGN.md` §6 and `motion.json`'s `keepHeldPause`. Under Reduce Motion the held pause
         * is not shortened — it is the entire remaining ceremony. Taking it away is what turns the
         * reduced variant into a disabled feature.
         *
         * At `none` it stays zero: that intensity is a re-read of a vault already opened, and
         * there is nothing to anticipate a second time.
         */
        private fun heldPause(
            spec: AvCeremonySpec,
            intensity: AvCeremonyIntensity,
            reduceMotion: Boolean,
        ): Int = when {
            !reduceMotion -> spec.heldPauseMs
            !AvMotion.Reduced.keepHeldPause -> 0
            intensity == AvCeremonyIntensity.NONE -> spec.heldPauseMs
            else -> maxOf(spec.heldPauseMs, AvMotion.Reduced.holdMs)
        }

        private fun intensityFor(occasion: String): AvCeremonyIntensity =
            AvCeremony.forOccasion[occasion] ?: AvCeremony.default

        private const val REVISIT = "revisit"
    }
}
