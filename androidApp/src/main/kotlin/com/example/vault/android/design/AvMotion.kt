package com.example.vault.android.design

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.example.vault.shared.design.generated.AvCeremony as CeremonyTokens
import com.example.vault.shared.design.generated.AvCeremonyIntensity
import com.example.vault.shared.design.generated.AvCeremonySpec
import com.example.vault.shared.design.generated.AvMotion as Tokens
import com.example.vault.shared.design.generated.AvSpring

/**
 * Motion, converted from the authored physics.
 *
 * This is the file `DESIGN.md` §3 turns on: *"weight comes from motion, not texture."* There is
 * no paper grain and no noise overlay anywhere in this app; the card reads as a real object
 * entirely because of what happens here.
 *
 * ## The conversion is already done, and must not be redone
 *
 * `shared/design/motion.json` authors each spring once as `{mass, stiffness, dampingRatio}`.
 * Compose's `spring()` pins mass at 1 and derives its natural frequency from stiffness alone, so
 * a spring authored with a mass other than 1 — both ceremony springs are — needs its stiffness
 * rescaled. The generator does that and emits [AvSpring.composeStiffness].
 *
 * **Never build a spec from [AvSpring.stiffness].** `ceremonyRise` is authored at mass 1.35 and
 * stiffness 225; the Compose-correct stiffness is 166.67. Reading the raw value makes the most
 * important animation in the product 35% too fast, and nothing fails — it just stops feeling
 * like an occasion.
 *
 * ## Nothing is bouncy
 *
 * Every damping ratio in the token set is ≥ 1.0. `DESIGN.md` §6: slightly over-damped, weighted
 * and calm; cards move like paper being moved, not like screens sliding. If a spec here ever
 * ends up under-damped, the token changed and the change is wrong.
 */

/** The authored physics in Compose's parameterisation. */
fun <T> AvSpring.spec(): SpringSpec<T> =
    spring(dampingRatio = composeDampingRatio, stiffness = composeStiffness)

/** As [spec], for the many APIs that ask for a [FiniteAnimationSpec]. */
fun <T> AvSpring.finiteSpec(): FiniteAnimationSpec<T> = spec()

/**
 * The same motion, honouring Reduce Motion.
 *
 * `DESIGN.md` §6: a full ceremony is genuinely harmful with a vestibular disorder, *and* the
 * reduced variant must still feel like an occasion — a cross-fade with held timing, not a
 * disabled feature. So the movement is replaced by [AvMotion.Reduced.crossFadeMs], and the held
 * pause is kept (see [avHeldPauseMs]).
 */
fun <T> AvSpring.specRespecting(reduceMotion: Boolean): AnimationSpec<T> =
    if (reduceMotion) tween(Tokens.Reduced.crossFadeMs) else spec()

/** The authored springs, by role. */
object AvMotion {
    /** A card being moved to the next one. */
    val cardAdvance: AvSpring = Tokens.cardAdvance

    /** A card coming to rest. */
    val cardSettle: AvSpring = Tokens.cardSettle

    /** A sheet rising. */
    val sheet: AvSpring = Tokens.sheet

    /** A press giving very slightly under the finger. Short, over-damped, never bouncy. */
    val microTap: AvSpring = Tokens.microTap

    /** Ceremony only (`DESIGN.md` §7). Never reached for outside the reveal — §6 and §13. */
    val ceremonyRise: AvSpring = Tokens.ceremonyRise

    /** Ceremony only. The settle at the end of a card's arrival. */
    val ceremonySettle: AvSpring = Tokens.ceremonySettle

    /** The reduced-motion substitutes, verbatim from the tokens. */
    object Reduced {
        val crossFadeMs: Int = Tokens.Reduced.crossFadeMs
        val holdMs: Int = Tokens.Reduced.holdMs

        /** True. The held pause is most of the ceremony and survives Reduce Motion. */
        val keepHeldPause: Boolean = Tokens.Reduced.keepHeldPause
    }
}

// ── Reduce Motion ────────────────────────────────────────────────────────────────────────────

/**
 * Whether the reader has asked for less movement.
 *
 * Android has no single "prefers-reduced-motion" flag. What it has is the animator duration
 * scale, which both Developer options and the accessibility *Remove animations* toggle write to,
 * and which is set to `0` when either asks for stillness. Both surfaces land on the same value,
 * so that is the one to read.
 *
 * It is observed rather than sampled once: it can be changed while the app is open, and a reader
 * who turns animations off mid-reveal means it immediately.
 */
val LocalAvReduceMotion = staticCompositionLocalOf { false }

@Composable
fun rememberAvReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var reduce by remember(resolver) { mutableStateOf(animatorDurationScale(resolver) == 0f) }

    DisposableEffect(resolver) {
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduce = animatorDurationScale(resolver) == 0f
            }
        }
        // A restricted profile or a stripped ROM can refuse the observer. Failing to watch the
        // setting must never take the app down; the sampled value still stands.
        runCatching { resolver.registerContentObserver(uri, false, observer) }
        onDispose { runCatching { resolver.unregisterContentObserver(observer) } }
    }
    return reduce
}

private fun animatorDurationScale(resolver: ContentResolver): Float =
    runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)

// ── Ceremony ─────────────────────────────────────────────────────────────────────────────────

/**
 * How much ceremony this reveal gets.
 *
 * `DESIGN.md` §7.1: intensity is a **token, not a hardcoded flow**. Birthday is `full` and that
 * covers all of v1, but Stage 2 adds *"someone going through a hard time"* and celebratory
 * choreography lands badly there. The flow is written once and reads its numbers from
 * [AvCeremonySpec]; nothing branches on the occasion except this local.
 */
val LocalAvCeremonyIntensity = staticCompositionLocalOf { CeremonyTokens.default }

/** The parameters for an intensity. */
object AvCeremony {
    val default: AvCeremonyIntensity = CeremonyTokens.default

    fun spec(intensity: AvCeremonyIntensity): AvCeremonySpec = CeremonyTokens.spec(intensity)

    /**
     * Which intensity an occasion gets. Keys are the occasion strings the collection carries
     * (`birthday`, `hardTime`, `anytime`, `revisit`); an unknown one falls to [default] rather
     * than to no ceremony, because a reveal with no ceremony is a bug that reads as a shrug.
     */
    fun forOccasion(occasion: String): AvCeremonyIntensity =
        CeremonyTokens.forOccasion[occasion] ?: default
}

/**
 * The spec for the ceremony currently in scope, already adjusted for Reduce Motion.
 *
 * The pauses survive: `AvMotion.Reduced.keepHeldPause` is what keeps a reduced reveal an
 * occasion instead of a disabled feature. Only the *movement* is substituted, and that
 * substitution happens in [specRespecting] at each animated property.
 */
@Composable
fun avCeremonySpec(): AvCeremonySpec = AvCeremony.spec(LocalAvCeremonyIntensity.current)

/**
 * The pause before anything happens — the anticipation that `DESIGN.md` §7 calls most of the
 * ceremony.
 *
 * Under Reduce Motion the *longer* of the ceremony's own held pause and the reduced hold is
 * used, never zero. Removing the pause would be removing the ceremony while keeping the reveal,
 * which is the wrong half to delete.
 */
@Composable
fun avHeldPauseMs(): Int {
    val ceremony = avCeremonySpec()
    val reduce = LocalAvReduceMotion.current
    return when {
        !reduce -> ceremony.heldPauseMs
        !AvMotion.Reduced.keepHeldPause -> 0
        else -> maxOf(ceremony.heldPauseMs, AvMotion.Reduced.holdMs)
    }
}
