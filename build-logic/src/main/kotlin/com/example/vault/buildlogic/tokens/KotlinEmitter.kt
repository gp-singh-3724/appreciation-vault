package com.example.vault.buildlogic.tokens

import java.util.Locale

/**
 * Emits `shared/.../design/generated/Tokens.kt`.
 *
 * Constraint that shapes everything here: **the shared module must not depend on Compose.**
 * So there is no `Color`, no `Dp`, no `TextUnit` and no `AnimationSpec` in the output — just a
 * value class over a Long and plain Floats. The Compose-side conversion belongs in the Android
 * app, where Compose is already a dependency; putting it here would pull a UI toolkit into the
 * module the widget, the worker fixtures and the tests all share.
 */
internal object KotlinEmitter {

    const val PACKAGE = "com.example.vault.shared.design.generated"

    fun emit(t: DesignTokens, springs: List<EmittedSpring>): String = buildString {
        appendLine(header())
        appendLine("package $PACKAGE")
        appendLine()
        appendLine("import kotlin.jvm.JvmInline")
        appendLine()

        colour(t.colour)
        type(t.type)
        spacing(t.spacing)
        radius(t.radius)
        elevation(t.elevation)
        motion(t.motion, springs)
        ceremony(t.ceremony)
    }

    private fun header(): String = """
        |// GENERATED FILE — DO NOT EDIT.
        |//
        |// Source of truth: shared/design/*.json (the only hand-edited design artefact).
        |// Regenerate:      make tokens      — or ./gradlew generateTokens
        |// Verify:          ./gradlew checkTokens
        |//
        |// This file is committed on purpose: a fresh clone must build the Android app with a JDK
        |// and nothing else. Editing it by hand is silently reverted by the next build, and
        |// checkTokens will fail the build in the meantime.
        |//
        |// No Compose types appear below. The shared module is shared with the worker fixtures and
        |// the tests; the Color/Dp/AnimationSpec conversion lives in the Android app.
    """.trimMargin()

    // ---- colour ------------------------------------------------------------------------------

    private fun StringBuilder.colour(c: ColourTokens) {
        appendLine("/** 32-bit ARGB, packed. A value class so a palette costs nothing at runtime. */")
        appendLine("@JvmInline")
        appendLine("public value class AvColor(public val argb: Long) {")
        appendLine("    public val alphaChannel: Int get() = ((argb shr 24) and 0xFF).toInt()")
        appendLine("    public val redChannel: Int get() = ((argb shr 16) and 0xFF).toInt()")
        appendLine("    public val greenChannel: Int get() = ((argb shr 8) and 0xFF).toInt()")
        appendLine("    public val blueChannel: Int get() = (argb and 0xFF).toInt()")
        appendLine("}")
        appendLine()
        appendLine("public enum class AvMode { DARK, LIGHT }")
        appendLine()

        val roles = c.dark.swatches.keys.toList()
        appendLine("/**")
        appendLine(" * Both modes carry identical key sets — enforced at build time, with no inheritance and")
        appendLine(" * no fallback mode. Dark is authored first and light is authored separately; neither is")
        appendLine(" * computed from the other.")
        appendLine(" */")
        appendLine("public class AvPalette internal constructor(")
        appendLine("    public val mode: AvMode,")
        roles.forEach { appendLine("    public val $it: AvColor,") }
        appendLine(")")
        appendLine()
        appendLine("public object AvColours {")
        for (p in c.modes) {
            appendLine()
            appendLine("    public val ${p.mode}: AvPalette = AvPalette(")
            appendLine("        mode = AvMode.${p.mode.uppercase(Locale.ROOT)},")
            roles.forEach { r ->
                val s = p.swatches.getValue(r)
                appendLine("        $r = AvColor(${hex(s.argb)}), // ${s.hex}")
            }
            appendLine("    )")
        }
        appendLine()
        appendLine("    public fun of(mode: AvMode): AvPalette = when (mode) {")
        appendLine("        AvMode.DARK -> dark")
        appendLine("        AvMode.LIGHT -> light")
        appendLine("    }")
        appendLine("}")
        appendLine()
    }

    // ---- type --------------------------------------------------------------------------------

    private fun StringBuilder.type(t: TypeTokens) {
        appendLine("public enum class AvFontFamily { ${t.families.joinToString { screaming(it.key) }} }")
        appendLine()
        appendLine("public class AvFontStack internal constructor(")
        appendLine("    public val name: String,")
        appendLine("    public val stack: List<String>,")
        appendLine("    public val weights: List<Int>,")
        appendLine("    public val scripts: List<String>,")
        appendLine(")")
        appendLine()
        appendLine("public class AvTextStyle internal constructor(")
        appendLine("    public val family: AvFontFamily,")
        appendLine("    /** Scale-independent pixels at 100% text size. Every surface is content-sized. */")
        appendLine("    public val sizeSp: Float,")
        appendLine("    /**")
        appendLine("     * A UNITLESS MULTIPLIER, always. Never convert this to a fixed dp or px line height:")
        appendLine("     * Devanagari and Gurmukhi line boxes are taller than Latin's and a fixed value clips")
        appendLine("     * them. Multiply it by the resolved font size at draw time.")
        appendLine("     */")
        appendLine("    public val lineHeight: Float,")
        appendLine("    public val weight: Int,")
        appendLine("    public val trackingEm: Float,")
        appendLine(")")
        appendLine()
        appendLine("public object AvType {")
        appendLine()
        for (r in t.roles) {
            appendLine("    public val ${r.key}: AvTextStyle = AvTextStyle(")
            appendLine("        family = AvFontFamily.${screaming(r.family)},")
            appendLine("        sizeSp = ${f(r.sizeSp)},")
            appendLine("        lineHeight = ${f(r.lineHeight)},")
            appendLine("        weight = ${r.weight},")
            appendLine("        trackingEm = ${f(r.trackingEm)},")
            appendLine("    )")
        }
        appendLine()
        appendLine("    public val families: Map<AvFontFamily, AvFontStack> = mapOf(")
        for (fam in t.families) {
            appendLine("        AvFontFamily.${screaming(fam.key)} to AvFontStack(")
            appendLine("            name = ${q(fam.name)},")
            appendLine("            stack = listOf(${fam.stack.joinToString { q(it) }}),")
            appendLine("            weights = listOf(${fam.weights.joinToString()}),")
            appendLine("            scripts = listOf(${fam.scripts.joinToString { q(it) }}),")
            appendLine("        ),")
        }
        appendLine("    )")
        appendLine()
        appendLine("    /** Generous measure, in characters, so it grows with the reader's text size. */")
        appendLine("    public object Measure {")
        t.measureCh.forEach { (k, v) -> appendLine("        public const val $k: Int = $v") }
        appendLine("    }")
        appendLine("}")
        appendLine()
    }

    // ---- spacing and radius --------------------------------------------------------------------

    private fun StringBuilder.spacing(s: SpacingTokens) {
        appendLine("/** Device-independent pixels. Minima are minima — nothing here is a fixed height. */")
        appendLine("public object AvSpacing {")
        for (g in s.groups) {
            appendLine()
            appendLine("    public object ${pascal(g.key)} {")
            g.values.forEach { (k, v) -> appendLine("        public const val $k: Float = ${f(v)}") }
            appendLine("    }")
        }
        appendLine("}")
        appendLine()
    }

    private fun StringBuilder.radius(r: RadiusTokens) {
        appendLine("/** Device-independent pixels. */")
        appendLine("public object AvRadius {")
        r.values.forEach { (k, v) -> appendLine("    public const val $k: Float = ${f(v)}") }
        appendLine("}")
        appendLine()
    }

    // ---- elevation -----------------------------------------------------------------------------

    private fun StringBuilder.elevation(e: ElevationTokens) {
        appendLine("public enum class AvShadowKind { DROP, INNER }")
        appendLine()
        appendLine("public class AvShadowLayer internal constructor(")
        appendLine("    public val kind: AvShadowKind,")
        appendLine("    public val xDp: Float,")
        appendLine("    public val yDp: Float,")
        appendLine("    public val blurDp: Float,")
        appendLine("    public val spreadDp: Float,")
        appendLine("    public val colour: AvColor,")
        appendLine(")")
        appendLine()
        appendLine("/** Glance and WidgetKit render none of these. The widget survives on edge and type. */")
        appendLine("public class AvElevationLevel internal constructor(public val layers: List<AvShadowLayer>)")
        appendLine()
        appendLine("public object AvElevation {")
        for (lv in e.levels) {
            appendLine()
            appendLine("    public val ${lv.key}: AvElevationLevel = AvElevationLevel(")
            if (lv.layers.isEmpty()) {
                appendLine("        layers = emptyList(),")
            } else {
                appendLine("        layers = listOf(")
                for (l in lv.layers) {
                    appendLine(
                        "            AvShadowLayer(AvShadowKind.${l.kind.uppercase(Locale.ROOT)}, " +
                            "${f(l.x)}, ${f(l.y)}, ${f(l.blur)}, ${f(l.spread)}, " +
                            "AvColor(${hex(l.swatch.argb)})),"
                    )
                }
                appendLine("        ),")
            }
            appendLine("    )")
        }
        appendLine()
        appendLine("    public val all: Map<String, AvElevationLevel> = mapOf(")
        e.levels.forEach { appendLine("        ${q(it.key)} to ${it.key},") }
        appendLine("    )")
        appendLine("}")
        appendLine()
    }

    // ---- motion --------------------------------------------------------------------------------

    private fun StringBuilder.motion(m: MotionTokens, springs: List<EmittedSpring>) {
        appendLine("/** A cubic-bezier's two control points; P0 is (0,0) and P3 is (1,1). */")
        appendLine("public class AvBezier internal constructor(")
        appendLine("    public val p1x: Float,")
        appendLine("    public val p1y: Float,")
        appendLine("    public val p2x: Float,")
        appendLine("    public val p2y: Float,")
        appendLine(")")
        appendLine()
        appendLine("/**")
        appendLine(" * Authored once as physics. The Compose and Svelte numbers below are the same motion in")
        appendLine(" * two parameterisations, not two guesses: Compose pins mass at 1 and takes")
        appendLine(" * naturalFrequency = sqrt(stiffness), Svelte integrates per frame at 60fps.")
        appendLine(" */")
        appendLine("public class AvSpring internal constructor(")
        appendLine("    public val mass: Float,")
        appendLine("    public val stiffness: Float,")
        appendLine("    public val dampingRatio: Float,")
        appendLine("    /** True for the reveal. Ceremony springs get no easing curve — see [cssBezier]. */")
        appendLine("    public val ceremony: Boolean,")
        appendLine("    /** Pass straight to androidx.compose.animation.core.spring(). */")
        appendLine("    public val composeStiffness: Float,")
        appendLine("    public val composeDampingRatio: Float,")
        appendLine("    /** Pass straight to svelte/motion Spring. Frame-normalised; different units. */")
        appendLine("    public val svelteStiffness: Float,")
        appendLine("    public val svelteDamping: Float,")
        appendLine("    /** Time to settle within 1% of target — the visible end of the motion. */")
        appendLine("    public val settleMs: Int,")
        appendLine("    /** Non-ceremony only. Null for the reveal: no bezier carries a held pause. */")
        appendLine("    public val cssBezier: AvBezier?,")
        appendLine(")")
        appendLine()
        appendLine("public object AvMotion {")
        for (s in springs) {
            appendLine()
            appendLine("    public val ${s.token.key}: AvSpring = AvSpring(")
            appendLine("        mass = ${f(s.token.mass)},")
            appendLine("        stiffness = ${f(s.token.stiffness)},")
            appendLine("        dampingRatio = ${f(s.token.dampingRatio)},")
            appendLine("        ceremony = ${s.token.ceremony},")
            appendLine("        composeStiffness = ${f(s.composeStiffness)},")
            appendLine("        composeDampingRatio = ${f(s.composeDampingRatio)},")
            appendLine("        svelteStiffness = ${f(round6(s.svelteStiffness))},")
            appendLine("        svelteDamping = ${f(round6(s.svelteDamping))},")
            appendLine("        settleMs = ${s.settleMs},")
            val b = s.bezier
            if (b == null) {
                appendLine("        cssBezier = null,")
            } else {
                appendLine("        cssBezier = AvBezier(${f(b.p1x)}, ${f(b.p1y)}, ${f(b.p2x)}, ${f(b.p2y)}),")
            }
            appendLine("    )")
        }
        appendLine()
        appendLine("    public val all: Map<String, AvSpring> = mapOf(")
        springs.forEach { appendLine("        ${q(it.token.key)} to ${it.token.key},") }
        appendLine("    )")
        appendLine()
        appendLine("    /**")
        appendLine("     * Reduce Motion. Still an occasion: a cross-fade with held timing, not a disabled")
        appendLine("     * feature. keepHeldPause is what keeps it the former.")
        appendLine("     */")
        appendLine("    public object Reduced {")
        appendLine("        public const val substitute: String = ${q(m.reduced.substitute)}")
        appendLine("        public const val crossFadeMs: Int = ${m.reduced.crossFadeMs}")
        appendLine("        public const val holdMs: Int = ${m.reduced.holdMs}")
        appendLine("        public const val keepHeldPause: Boolean = ${m.reduced.keepHeldPause}")
        appendLine("    }")
        appendLine("}")
        appendLine()
    }

    // ---- ceremony ------------------------------------------------------------------------------

    private fun StringBuilder.ceremony(c: CeremonyTokens) {
        appendLine("public enum class AvCeremonyIntensity { ${c.intensities.joinToString { screaming(it.key) }} }")
        appendLine()
        appendLine("public class AvCeremonySpec internal constructor(")
        appendLine("    public val heldPauseMs: Int,")
        appendLine("    public val perCardPauseMs: Int,")
        appendLine("    public val entrySpring: AvSpring,")
        appendLine("    public val settleSpring: AvSpring,")
        appendLine("    public val haptic: String,")
        appendLine("    /** A ceiling, not a setting. Sound is off by default at every intensity. */")
        appendLine("    public val soundOptIn: Boolean,")
        appendLine("    /** Progress is the physical stack. There is no bar and there is no count. */")
        appendLine("    public val stackVisible: Boolean,")
        appendLine(")")
        appendLine()
        appendLine("public object AvCeremony {")
        appendLine()
        appendLine("    public val default: AvCeremonyIntensity = AvCeremonyIntensity.${screaming(c.default)}")
        for (i in c.intensities) {
            appendLine()
            appendLine("    public val ${i.key}: AvCeremonySpec = AvCeremonySpec(")
            appendLine("        heldPauseMs = ${i.heldPauseMs},")
            appendLine("        perCardPauseMs = ${i.perCardPauseMs},")
            appendLine("        entrySpring = AvMotion.${i.entrySpring},")
            appendLine("        settleSpring = AvMotion.${i.settleSpring},")
            appendLine("        haptic = ${q(i.haptic)},")
            appendLine("        soundOptIn = ${i.soundOptIn},")
            appendLine("        stackVisible = ${i.stackVisible},")
            appendLine("    )")
        }
        appendLine()
        appendLine("    public fun spec(intensity: AvCeremonyIntensity): AvCeremonySpec = when (intensity) {")
        c.intensities.forEach {
            appendLine("        AvCeremonyIntensity.${screaming(it.key)} -> ${it.key}")
        }
        appendLine("    }")
        appendLine()
        appendLine("    /** Occasion decides intensity; the flow itself is written once. */")
        appendLine("    public val forOccasion: Map<String, AvCeremonyIntensity> = mapOf(")
        c.occasions.forEach { (o, i) ->
            appendLine("        ${q(o)} to AvCeremonyIntensity.${screaming(i)},")
        }
        appendLine("    )")
        appendLine("}")
    }

    // ---- formatting ------------------------------------------------------------------------------

    private fun hex(argb: Long): String = String.format(Locale.ROOT, "0x%08XL", argb)

    private fun q(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun round6(v: Double): Double = Math.round(v * 1_000_000.0) / 1_000_000.0

    /** Deterministic Float literal: shortest form that round-trips, always suffixed. */
    private fun f(v: Double): String {
        val s = String.format(Locale.ROOT, "%.6f", v).trimEnd('0')
        return (if (s.endsWith(".")) s + "0" else s) + "f"
    }

    private fun screaming(key: String): String =
        key.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase(Locale.ROOT)

    private fun pascal(key: String): String =
        key.replaceFirstChar { it.uppercase(Locale.ROOT) }
}
