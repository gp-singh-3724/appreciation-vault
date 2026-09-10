// GENERATED FILE — DO NOT EDIT.
//
// Source of truth: shared/design/*.json (the only hand-edited design artefact).
// Regenerate:      make tokens      — or ./gradlew generateTokens
// Verify:          ./gradlew checkTokens
//
// This file is committed on purpose: a fresh clone must build the Android app with a JDK
// and nothing else. Editing it by hand is silently reverted by the next build, and
// checkTokens will fail the build in the meantime.
//
// No Compose types appear below. The shared module is shared with the worker fixtures and
// the tests; the Color/Dp/AnimationSpec conversion lives in the Android app.
package com.example.vault.shared.design.generated

import kotlin.jvm.JvmInline

/** 32-bit ARGB, packed. A value class so a palette costs nothing at runtime. */
@JvmInline
public value class AvColor(public val argb: Long) {
    public val alphaChannel: Int get() = ((argb shr 24) and 0xFF).toInt()
    public val redChannel: Int get() = ((argb shr 16) and 0xFF).toInt()
    public val greenChannel: Int get() = ((argb shr 8) and 0xFF).toInt()
    public val blueChannel: Int get() = (argb and 0xFF).toInt()
}

public enum class AvMode { DARK, LIGHT }

/**
 * Both modes carry identical key sets — enforced at build time, with no inheritance and
 * no fallback mode. Dark is authored first and light is authored separately; neither is
 * computed from the other.
 */
public class AvPalette internal constructor(
    public val mode: AvMode,
    public val ground: AvColor,
    public val surface: AvColor,
    public val surfaceSunken: AvColor,
    public val edge: AvColor,
    public val edgeSubtle: AvColor,
    public val ink: AvColor,
    public val inkMuted: AvColor,
    public val inkDim: AvColor,
    public val accent: AvColor,
    public val accentEmphasis: AvColor,
    public val accentEdge: AvColor,
    public val onAccent: AvColor,
    public val photoPlaceholder: AvColor,
    public val markIdle: AvColor,
    public val scrim: AvColor,
)

public object AvColours {

    public val dark: AvPalette = AvPalette(
        mode = AvMode.DARK,
        ground = AvColor(0xFF14110EL), // #14110E
        surface = AvColor(0xFF221D17L), // #221D17
        surfaceSunken = AvColor(0xFF1D1915L), // #1D1915
        edge = AvColor(0xFF362E24L), // #362E24
        edgeSubtle = AvColor(0xFF2E271FL), // #2E271F
        ink = AvColor(0xFFF0E8DCL), // #F0E8DC
        inkMuted = AvColor(0xFFB0A392L), // #B0A392
        inkDim = AvColor(0xFF968A7AL), // #968A7A
        accent = AvColor(0xFFD89B4AL), // #D89B4A
        accentEmphasis = AvColor(0xFFE8B36AL), // #E8B36A
        accentEdge = AvColor(0xFF6E5730L), // #6E5730
        onAccent = AvColor(0xFF14110EL), // #14110E
        photoPlaceholder = AvColor(0xFF3D3226L), // #3D3226
        markIdle = AvColor(0xFF3B3228L), // #3B3228
        scrim = AvColor(0xFF0E0C0AL), // #0E0C0A
    )

    public val light: AvPalette = AvPalette(
        mode = AvMode.LIGHT,
        ground = AvColor(0xFFFBF7F0L), // #FBF7F0
        surface = AvColor(0xFFF4EFE6L), // #F4EFE6
        surfaceSunken = AvColor(0xFFEFE8DBL), // #EFE8DB
        edge = AvColor(0xFFDED4C2L), // #DED4C2
        edgeSubtle = AvColor(0xFFE7DFCEL), // #E7DFCE
        ink = AvColor(0xFF211D18L), // #211D18
        inkMuted = AvColor(0xFF544A3EL), // #544A3E
        inkDim = AvColor(0xFF6B6052L), // #6B6052
        accent = AvColor(0xFF845516L), // #845516
        accentEmphasis = AvColor(0xFF6B4310L), // #6B4310
        accentEdge = AvColor(0xFFC9AE84L), // #C9AE84
        onAccent = AvColor(0xFFFBF7F0L), // #FBF7F0
        photoPlaceholder = AvColor(0xFFE2D6C0L), // #E2D6C0
        markIdle = AvColor(0xFFDED4C2L), // #DED4C2
        scrim = AvColor(0xFF211D18L), // #211D18
    )

    public fun of(mode: AvMode): AvPalette = when (mode) {
        AvMode.DARK -> dark
        AvMode.LIGHT -> light
    }
}

public enum class AvFontFamily { BODY, UI, DEVANAGARI, GURMUKHI, TAMIL }

public class AvFontStack internal constructor(
    public val name: String,
    public val stack: List<String>,
    public val weights: List<Int>,
    public val scripts: List<String>,
)

public class AvTextStyle internal constructor(
    public val family: AvFontFamily,
    /** Scale-independent pixels at 100% text size. Every surface is content-sized. */
    public val sizeSp: Float,
    /**
     * A UNITLESS MULTIPLIER, always. Never convert this to a fixed dp or px line height:
     * Devanagari and Gurmukhi line boxes are taller than Latin's and a fixed value clips
     * them. Multiply it by the resolved font size at draw time.
     */
    public val lineHeight: Float,
    public val weight: Int,
    public val trackingEm: Float,
)

public object AvType {

    public val message: AvTextStyle = AvTextStyle(
        family = AvFontFamily.BODY,
        sizeSp = 19.0f,
        lineHeight = 1.56f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val messageIndic: AvTextStyle = AvTextStyle(
        family = AvFontFamily.DEVANAGARI,
        sizeSp = 18.0f,
        lineHeight = 1.72f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val messageGurmukhi: AvTextStyle = AvTextStyle(
        family = AvFontFamily.GURMUKHI,
        sizeSp = 18.5f,
        lineHeight = 1.64f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val messageTamil: AvTextStyle = AvTextStyle(
        family = AvFontFamily.TAMIL,
        sizeSp = 18.0f,
        lineHeight = 1.78f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val title: AvTextStyle = AvTextStyle(
        family = AvFontFamily.BODY,
        sizeSp = 18.0f,
        lineHeight = 1.45f,
        weight = 600,
        trackingEm = 0.0f,
    )
    public val prose: AvTextStyle = AvTextStyle(
        family = AvFontFamily.BODY,
        sizeSp = 17.0f,
        lineHeight = 1.6f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val proseInput: AvTextStyle = AvTextStyle(
        family = AvFontFamily.BODY,
        sizeSp = 16.0f,
        lineHeight = 1.55f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val uiLarge: AvTextStyle = AvTextStyle(
        family = AvFontFamily.UI,
        sizeSp = 15.0f,
        lineHeight = 1.4f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val uiBase: AvTextStyle = AvTextStyle(
        family = AvFontFamily.UI,
        sizeSp = 14.0f,
        lineHeight = 1.45f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val uiSmall: AvTextStyle = AvTextStyle(
        family = AvFontFamily.UI,
        sizeSp = 13.0f,
        lineHeight = 1.45f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val eyebrow: AvTextStyle = AvTextStyle(
        family = AvFontFamily.UI,
        sizeSp = 12.0f,
        lineHeight = 1.3f,
        weight = 500,
        trackingEm = 0.11f,
    )
    public val widgetBody: AvTextStyle = AvTextStyle(
        family = AvFontFamily.BODY,
        sizeSp = 17.0f,
        lineHeight = 1.5f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val widgetAttr: AvTextStyle = AvTextStyle(
        family = AvFontFamily.UI,
        sizeSp = 12.5f,
        lineHeight = 1.4f,
        weight = 400,
        trackingEm = 0.0f,
    )
    public val widgetLabel: AvTextStyle = AvTextStyle(
        family = AvFontFamily.UI,
        sizeSp = 11.5f,
        lineHeight = 1.3f,
        weight = 500,
        trackingEm = 0.11f,
    )

    public val families: Map<AvFontFamily, AvFontStack> = mapOf(
        AvFontFamily.BODY to AvFontStack(
            name = "Source Serif 4",
            stack = listOf("Source Serif 4", "Noto Serif Devanagari", "Noto Serif Gurmukhi", "Noto Serif Tamil", "Georgia", "serif"),
            weights = listOf(400, 600),
            scripts = listOf("latin"),
        ),
        AvFontFamily.UI to AvFontStack(
            name = "Instrument Sans",
            stack = listOf("Instrument Sans", "Noto Serif Devanagari", "Noto Serif Gurmukhi", "Noto Serif Tamil", "system-ui", "sans-serif"),
            weights = listOf(400, 500),
            scripts = listOf("latin"),
        ),
        AvFontFamily.DEVANAGARI to AvFontStack(
            name = "Noto Serif Devanagari",
            stack = listOf("Noto Serif Devanagari", "Source Serif 4", "serif"),
            weights = listOf(400),
            scripts = listOf("devanagari"),
        ),
        AvFontFamily.GURMUKHI to AvFontStack(
            name = "Noto Serif Gurmukhi",
            stack = listOf("Noto Serif Gurmukhi", "Source Serif 4", "serif"),
            weights = listOf(400),
            scripts = listOf("gurmukhi"),
        ),
        AvFontFamily.TAMIL to AvFontStack(
            name = "Noto Serif Tamil",
            stack = listOf("Noto Serif Tamil", "Source Serif 4", "serif"),
            weights = listOf(400),
            scripts = listOf("tamil"),
        ),
    )

    /** Generous measure, in characters, so it grows with the reader's text size. */
    public object Measure {
        public const val message: Int = 42
        public const val prose: Int = 46
    }
}

/** Device-independent pixels. Minima are minima — nothing here is a fixed height. */
public object AvSpacing {

    public object Scale {
        public const val xxs: Float = 2.0f
        public const val xs: Float = 4.0f
        public const val sm: Float = 6.0f
        public const val base: Float = 8.0f
        public const val md: Float = 14.0f
        public const val lg: Float = 20.0f
        public const val xl: Float = 26.0f
        public const val xxl: Float = 34.0f
        public const val xxxl: Float = 44.0f
    }

    public object Component {
        public const val screenPaddingX: Float = 26.0f
        public const val screenPaddingTop: Float = 40.0f
        public const val screenPaddingBottom: Float = 44.0f
        public const val cardPaddingX: Float = 22.0f
        public const val cardPaddingTop: Float = 22.0f
        public const val cardPaddingBottom: Float = 20.0f
        public const val cardGutterX: Float = 41.0f
        public const val cardWidth: Float = 308.0f
        public const val rowPaddingX: Float = 18.0f
        public const val rowPaddingY: Float = 14.0f
        public const val rowGap: Float = 8.0f
        public const val rowMinHeight: Float = 60.0f
        public const val attributionGapY: Float = 20.0f
        public const val stackOffsetY: Float = 11.0f
        public const val markGap: Float = 5.0f
        public const val markWidth: Float = 3.0f
        public const val controlHeight: Float = 52.0f
        public const val widgetPaddingX: Float = 21.0f
        public const val widgetPaddingY: Float = 20.0f
    }
}

/** Device-independent pixels. */
public object AvRadius {
    public const val card: Float = 18.0f
    public const val widget: Float = 22.0f
    public const val row: Float = 14.0f
    public const val input: Float = 12.0f
    public const val pill: Float = 26.0f
    public const val avatar: Float = 22.0f
    public const val mark: Float = 2.0f
    public const val photo: Float = 0.0f
}

public enum class AvShadowKind { DROP, INNER }

public class AvShadowLayer internal constructor(
    public val kind: AvShadowKind,
    public val xDp: Float,
    public val yDp: Float,
    public val blurDp: Float,
    public val spreadDp: Float,
    public val colour: AvColor,
)

/** Glance and WidgetKit render none of these. The widget survives on edge and type. */
public class AvElevationLevel internal constructor(public val layers: List<AvShadowLayer>)

public object AvElevation {

    public val none: AvElevationLevel = AvElevationLevel(
        layers = emptyList(),
    )

    public val card: AvElevationLevel = AvElevationLevel(
        layers = listOf(
            AvShadowLayer(AvShadowKind.DROP, 0.0f, 1.0f, 2.0f, 0.0f, AvColor(0x8C000000L)),
            AvShadowLayer(AvShadowKind.DROP, 0.0f, 18.0f, 40.0f, -16.0f, AvColor(0xD9000000L)),
            AvShadowLayer(AvShadowKind.INNER, 0.0f, 1.0f, 0.0f, 0.0f, AvColor(0x0BFFFFFFL)),
        ),
    )

    public val lifted: AvElevationLevel = AvElevationLevel(
        layers = listOf(
            AvShadowLayer(AvShadowKind.DROP, 0.0f, 3.0f, 4.0f, 0.0f, AvColor(0x99000000L)),
            AvShadowLayer(AvShadowKind.DROP, 0.0f, 28.0f, 56.0f, -20.0f, AvColor(0xE6000000L)),
            AvShadowLayer(AvShadowKind.INNER, 0.0f, 1.0f, 0.0f, 0.0f, AvColor(0x0DFFFFFFL)),
        ),
    )

    public val widget: AvElevationLevel = AvElevationLevel(
        layers = listOf(
            AvShadowLayer(AvShadowKind.DROP, 0.0f, 2.0f, 3.0f, 0.0f, AvColor(0x80000000L)),
            AvShadowLayer(AvShadowKind.DROP, 0.0f, 20.0f, 40.0f, -18.0f, AvColor(0xE6000000L)),
            AvShadowLayer(AvShadowKind.INNER, 0.0f, 1.0f, 0.0f, 0.0f, AvColor(0x0DFFFFFFL)),
        ),
    )

    public val all: Map<String, AvElevationLevel> = mapOf(
        "none" to none,
        "card" to card,
        "lifted" to lifted,
        "widget" to widget,
    )
}

/** A cubic-bezier's two control points; P0 is (0,0) and P3 is (1,1). */
public class AvBezier internal constructor(
    public val p1x: Float,
    public val p1y: Float,
    public val p2x: Float,
    public val p2y: Float,
)

/**
 * Authored once as physics. The Compose and Svelte numbers below are the same motion in
 * two parameterisations, not two guesses: Compose pins mass at 1 and takes
 * naturalFrequency = sqrt(stiffness), Svelte integrates per frame at 60fps.
 */
public class AvSpring internal constructor(
    public val mass: Float,
    public val stiffness: Float,
    public val dampingRatio: Float,
    /** True for the reveal. Ceremony springs get no easing curve — see [cssBezier]. */
    public val ceremony: Boolean,
    /** Pass straight to androidx.compose.animation.core.spring(). */
    public val composeStiffness: Float,
    public val composeDampingRatio: Float,
    /** Pass straight to svelte/motion Spring. Frame-normalised; different units. */
    public val svelteStiffness: Float,
    public val svelteDamping: Float,
    /** Time to settle within 1% of target — the visible end of the motion. */
    public val settleMs: Int,
    /** Non-ceremony only. Null for the reveal: no bezier carries a held pause. */
    public val cssBezier: AvBezier?,
)

public object AvMotion {

    public val cardAdvance: AvSpring = AvSpring(
        mass = 1.0f,
        stiffness = 305.0f,
        dampingRatio = 1.0f,
        ceremony = false,
        composeStiffness = 305.0f,
        composeDampingRatio = 1.0f,
        svelteStiffness = 0.084722f,
        svelteDamping = 0.582142f,
        settleMs = 381,
        cssBezier = AvBezier(0.244f, 0.207f, 0.178f, 0.972f),
    )

    public val cardSettle: AvSpring = AvSpring(
        mass = 1.0f,
        stiffness = 290.0f,
        dampingRatio = 1.05f,
        ceremony = false,
        composeStiffness = 290.0f,
        composeDampingRatio = 1.05f,
        svelteStiffness = 0.080556f,
        svelteDamping = 0.596029f,
        settleMs = 432,
        cssBezier = AvBezier(0.242f, 0.249f, 0.151f, 0.974f),
    )

    public val sheet: AvSpring = AvSpring(
        mass = 1.0f,
        stiffness = 220.0f,
        dampingRatio = 1.0f,
        ceremony = false,
        composeStiffness = 220.0f,
        composeDampingRatio = 1.0f,
        svelteStiffness = 0.061111f,
        svelteDamping = 0.494413f,
        settleMs = 448,
        cssBezier = AvBezier(0.244f, 0.207f, 0.178f, 0.972f),
    )

    public val microTap: AvSpring = AvSpring(
        mass = 1.0f,
        stiffness = 915.0f,
        dampingRatio = 1.0f,
        ceremony = false,
        composeStiffness = 915.0f,
        composeDampingRatio = 1.0f,
        svelteStiffness = 0.254167f,
        svelteDamping = 1.008299f,
        settleMs = 220,
        cssBezier = AvBezier(0.244f, 0.207f, 0.178f, 0.971f),
    )

    public val ceremonyRise: AvSpring = AvSpring(
        mass = 1.35f,
        stiffness = 225.0f,
        dampingRatio = 1.1f,
        ceremony = true,
        composeStiffness = 166.666667f,
        composeDampingRatio = 1.1f,
        svelteStiffness = 0.046296f,
        svelteDamping = 0.473365f,
        settleMs = 620,
        cssBezier = null,
    )

    public val ceremonySettle: AvSpring = AvSpring(
        mass = 1.5f,
        stiffness = 185.0f,
        dampingRatio = 1.15f,
        ceremony = true,
        composeStiffness = 123.333333f,
        composeDampingRatio = 1.15f,
        svelteStiffness = 0.034259f,
        svelteDamping = 0.425713f,
        settleMs = 776,
        cssBezier = null,
    )

    public val all: Map<String, AvSpring> = mapOf(
        "cardAdvance" to cardAdvance,
        "cardSettle" to cardSettle,
        "sheet" to sheet,
        "microTap" to microTap,
        "ceremonyRise" to ceremonyRise,
        "ceremonySettle" to ceremonySettle,
    )

    /**
     * Reduce Motion. Still an occasion: a cross-fade with held timing, not a disabled
     * feature. keepHeldPause is what keeps it the former.
     */
    public object Reduced {
        public const val substitute: String = "crossFade"
        public const val crossFadeMs: Int = 240
        public const val holdMs: Int = 900
        public const val keepHeldPause: Boolean = true
    }
}

public enum class AvCeremonyIntensity { FULL, GENTLE, NONE }

public class AvCeremonySpec internal constructor(
    public val heldPauseMs: Int,
    public val perCardPauseMs: Int,
    public val entrySpring: AvSpring,
    public val settleSpring: AvSpring,
    public val haptic: String,
    /** A ceiling, not a setting. Sound is off by default at every intensity. */
    public val soundOptIn: Boolean,
    /** Progress is the physical stack. There is no bar and there is no count. */
    public val stackVisible: Boolean,
)

public object AvCeremony {

    public val default: AvCeremonyIntensity = AvCeremonyIntensity.FULL

    public val full: AvCeremonySpec = AvCeremonySpec(
        heldPauseMs = 1200,
        perCardPauseMs = 260,
        entrySpring = AvMotion.ceremonyRise,
        settleSpring = AvMotion.ceremonySettle,
        haptic = "softImpactOnSettle",
        soundOptIn = true,
        stackVisible = true,
    )

    public val gentle: AvCeremonySpec = AvCeremonySpec(
        heldPauseMs = 700,
        perCardPauseMs = 160,
        entrySpring = AvMotion.cardAdvance,
        settleSpring = AvMotion.cardSettle,
        haptic = "softImpactOnSettle",
        soundOptIn = false,
        stackVisible = true,
    )

    public val none: AvCeremonySpec = AvCeremonySpec(
        heldPauseMs = 0,
        perCardPauseMs = 0,
        entrySpring = AvMotion.cardAdvance,
        settleSpring = AvMotion.cardSettle,
        haptic = "none",
        soundOptIn = false,
        stackVisible = true,
    )

    public fun spec(intensity: AvCeremonyIntensity): AvCeremonySpec = when (intensity) {
        AvCeremonyIntensity.FULL -> full
        AvCeremonyIntensity.GENTLE -> gentle
        AvCeremonyIntensity.NONE -> none
    }

    /** Occasion decides intensity; the flow itself is written once. */
    public val forOccasion: Map<String, AvCeremonyIntensity> = mapOf(
        "birthday" to AvCeremonyIntensity.FULL,
        "hardTime" to AvCeremonyIntensity.GENTLE,
        "anytime" to AvCeremonyIntensity.GENTLE,
        "revisit" to AvCeremonyIntensity.NONE,
    )
}
