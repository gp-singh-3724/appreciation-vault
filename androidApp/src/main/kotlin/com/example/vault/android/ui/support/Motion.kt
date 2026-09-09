package com.example.vault.android.ui.support

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import com.example.vault.android.design.AvMotion
import com.example.vault.android.design.rememberAvReduceMotion
import com.example.vault.android.design.spec
import com.example.vault.android.design.specRespecting
import com.example.vault.shared.design.generated.AvSpring

/**
 * Motion, as the screens name it.
 *
 * Every line below delegates to `com.example.vault.android.design.AvMotion`. Nothing here reads
 * a token, converts a spring or samples a system setting — the design package already does all
 * three, correctly (`AvSpring.composeStiffness`, not `AvSpring.stiffness`; the animator duration
 * scale observed rather than sampled once). This file exists only so a screen reads
 * `advanceSpring` instead of `AvMotion.cardAdvance`, and so there is one place to look when
 * asking which springs the screens are allowed to reach for.
 *
 * `DESIGN.md` §3: weight comes from motion, not texture. There are no grain bitmaps and no noise
 * overlays anywhere in this app; the card reads as an object because it moves like one.
 */

/** Whether the reader has asked for less movement. Observed, not sampled — see the design pkg. */
@Composable
fun rememberReducedMotion(): Boolean = rememberAvReduceMotion()

/** The authored physics in Compose's parameterisation. */
fun <T> AvSpring.compose(): FiniteAnimationSpec<T> = spec()

/**
 * The same motion, honouring Reduce Motion: the movement is replaced by a cross-fade, and any
 * held pause is kept. `DESIGN.md` §6 — the reduced variant is still an occasion.
 */
fun <T> AvSpring.composeRespecting(reducedMotion: Boolean): AnimationSpec<T> =
    specRespecting(reducedMotion)

/** The cross-fade duration used wherever a movement is replaced rather than merely shortened. */
val reducedCrossFadeMs: Int get() = AvMotion.Reduced.crossFadeMs

/** The held pause survives Reduce Motion — it is most of what makes an arrival feel like one. */
val reducedHoldMs: Int get() = AvMotion.Reduced.holdMs

/**
 * The springs these screens may use.
 *
 * `ceremonyRise` and `ceremonySettle` are deliberately absent: `DESIGN.md` §6 and §13 allow
 * celebratory motion in the reveal and nowhere else, and the reveal is not one of these screens.
 */
val tapSpring: AvSpring get() = AvMotion.microTap
val advanceSpring: AvSpring get() = AvMotion.cardAdvance
val settleSpring: AvSpring get() = AvMotion.cardSettle
val sheetSpring: AvSpring get() = AvMotion.sheet
