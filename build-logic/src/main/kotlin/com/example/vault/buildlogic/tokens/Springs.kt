package com.example.vault.buildlogic.tokens

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One authored spring, expressed for the three places it has to run.
 *
 * The point of authoring physics rather than durations is that these three are not guesses
 * about each other — Compose, Svelte and CSS each get the numbers that reproduce the *same*
 * motion in their own parameterisation. A designer changes `stiffness` once.
 */
internal data class EmittedSpring(
    val token: SpringToken,
    /** Compose fixes mass at 1 and defines naturalFrequency = sqrt(stiffness). */
    val composeStiffness: Double,
    val composeDampingRatio: Double,
    /** Svelte's Spring integrates per frame at 60fps with mass fixed at 1. Different units. */
    val svelteStiffness: Double,
    val svelteDamping: Double,
    /** Time for the step response to stay within 1% of its target. */
    val settleMs: Int,
    /** Fitted to this spring's own step response. Null for ceremony springs, on purpose. */
    val bezier: Bezier?,
) {
    val naturalFrequency: Double get() = sqrt(token.stiffness / token.mass)
}

internal data class Bezier(val p1x: Double, val p1y: Double, val p2x: Double, val p2y: Double)

internal object Springs {

    /**
     * 1% of the travel — the point at which the motion has visibly finished.
     *
     * This is what `settleMs` reports and what the CSS duration is set to, so it is the number
     * an implementer types. The springs are authored so that the card ones land inside the
     * 300-450ms band DESIGN.md §6 asks for; a tighter tolerance would report a longer duration
     * for the same motion and invite someone to "fix" it by stiffening the spring.
     */
    private const val SETTLE_TOLERANCE = 0.01

    /** Svelte's spring loop advances in frames, normalised against 60fps. */
    private const val SVELTE_FRAME_RATE = 60.0

    fun emit(t: SpringToken): EmittedSpring {
        require(t.mass > 0) { "motion.json.springs.${t.key}: mass must be positive" }
        require(t.stiffness > 0) { "motion.json.springs.${t.key}: stiffness must be positive" }
        require(t.dampingRatio > 0) { "motion.json.springs.${t.key}: dampingRatio must be positive" }

        val wn = sqrt(t.stiffness / t.mass) // rad/s
        val settleSeconds = settleTime(wn, t.dampingRatio)

        // Compose: SpringSimulation takes (dampingRatio, stiffness) with mass pinned to 1, and
        // its natural frequency is sqrt(stiffness). Dividing by mass is what preserves the feel
        // when a token is authored heavier than 1 (ceremonyRise is, deliberately).
        val composeStiffness = t.stiffness / t.mass

        // Svelte: x += v*dt and v += (stiffness*(target-x) - damping*v)*invMass, where dt is
        // measured in FRAMES (elapsed * 60 / 1000). So its time unit is 1/60 s, giving
        //   stiffness = (wn / 60)^2   and   damping = 2 * zeta * (wn / 60).
        // Its defaults (0.15, 0.8) come back out of this as wn = 23.2 rad/s, zeta = 1.03 —
        // which is the sanity check that the conversion is the right one.
        val wnFrames = wn / SVELTE_FRAME_RATE
        val svelteStiffness = wnFrames * wnFrames
        val svelteDamping = 2.0 * t.dampingRatio * wnFrames

        return EmittedSpring(
            token = t,
            composeStiffness = composeStiffness,
            composeDampingRatio = t.dampingRatio,
            svelteStiffness = svelteStiffness,
            svelteDamping = svelteDamping,
            settleMs = round(settleSeconds * 1000.0).toInt(),
            // DESIGN.md §12: a fitted bezier for NON-CEREMONY transitions only. The reveal is
            // choreography with a held pause in it, and no easing curve carries a held pause.
            bezier = if (t.ceremony) null else fitBezier(wn, t.dampingRatio, settleSeconds),
        )
    }

    /**
     * Unit step response of a second-order system, x(0) = 0, x(inf) = 1.
     * Closed form in all three damping regimes; no integrator, so the output is bit-stable
     * across machines and the committed files do not churn.
     */
    fun response(wn: Double, zeta: Double, t: Double): Double = when {
        zeta < 1.0 -> {
            val wd = wn * sqrt(1.0 - zeta * zeta)
            1.0 - exp(-zeta * wn * t) * (cos(wd * t) + (zeta * wn / wd) * sin(wd * t))
        }
        zeta == 1.0 -> 1.0 - exp(-wn * t) * (1.0 + wn * t)
        else -> {
            val s = sqrt(zeta * zeta - 1.0)
            val r1 = -wn * (zeta - s)
            val r2 = -wn * (zeta + s)
            1.0 - (r1 * exp(r2 * t) - r2 * exp(r1 * t)) / (r1 - r2)
        }
    }

    private fun settleTime(wn: Double, zeta: Double): Double {
        val step = 0.0005
        var last = 0.0
        var t = 0.0
        while (t < 12.0) {
            if (abs(response(wn, zeta, t) - 1.0) >= SETTLE_TOLERANCE) last = t
            t += step
        }
        return last + step
    }

    // ---- cubic-bezier fitting -------------------------------------------------------------
    //
    // P0 = (0,0), P3 = (1,1); the two control points are what CSS wants. The curve is fitted by
    // least squares against the spring's own normalised step response, so the CSS transition on
    // a hover state and the Compose spring on the same element agree to the eye. Coordinate
    // descent with a halving step: deterministic, so the committed CSS is reproducible.

    private const val SAMPLES = 96

    private fun fitBezier(wn: Double, zeta: Double, duration: Double): Bezier {
        val target = DoubleArray(SAMPLES + 1) { i ->
            val s = i.toDouble() / SAMPLES
            response(wn, zeta, s * duration)
        }

        var p = doubleArrayOf(0.25, 0.10, 0.25, 1.00)
        var best = error(p, target)
        var step = 0.5

        repeat(28) {
            var improved = true
            while (improved) {
                improved = false
                for (k in 0..3) {
                    for (dir in intArrayOf(1, -1)) {
                        val trial = p.copyOf()
                        trial[k] = clampParam(k, trial[k] + dir * step)
                        val e = error(trial, target)
                        if (e < best - 1e-12) {
                            best = e
                            p = trial
                            improved = true
                        }
                    }
                }
            }
            step /= 2.0
        }

        return Bezier(round3(p[0]), round3(p[1]), round3(p[2]), round3(p[3]))
    }

    /** x must stay in 0..1 or the curve is not a function of time; y may overshoot. */
    private fun clampParam(index: Int, v: Double): Double =
        if (index == 0 || index == 2) v.coerceIn(0.0, 1.0) else v.coerceIn(-0.5, 1.5)

    private fun error(p: DoubleArray, target: DoubleArray): Double {
        var sum = 0.0
        for (i in target.indices) {
            val s = i.toDouble() / SAMPLES
            val d = bezierY(p, s) - target[i]
            sum += d * d
        }
        return sum
    }

    private fun bezierY(p: DoubleArray, x: Double): Double {
        val t = solveForX(p[0], p[2], x)
        return curve(p[1], p[3], t)
    }

    private fun curve(c1: Double, c2: Double, t: Double): Double {
        val u = 1.0 - t
        return 3.0 * u * u * t * c1 + 3.0 * u * t * t * c2 + t * t * t
    }

    /** Bisection. x(t) is monotone because both x control points are held inside 0..1. */
    private fun solveForX(c1: Double, c2: Double, x: Double): Double {
        var lo = 0.0
        var hi = 1.0
        repeat(40) {
            val mid = (lo + hi) / 2.0
            if (curve(c1, c2, mid) < x) lo = mid else hi = mid
        }
        return (lo + hi) / 2.0
    }

    private fun round3(v: Double): Double = round(v * 1000.0) / 1000.0
}
