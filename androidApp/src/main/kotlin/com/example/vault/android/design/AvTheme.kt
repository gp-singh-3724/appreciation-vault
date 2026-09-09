package com.example.vault.android.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import com.example.vault.shared.design.generated.AvCeremonyIntensity
import com.example.vault.shared.design.generated.AvColours
import com.example.vault.shared.design.generated.AvMode
import com.example.vault.shared.design.generated.AvPalette

/**
 * The theme every screen in the app sits inside.
 *
 * It provides four things and nothing else: the palette, the resolved type scale, the shapes,
 * and the two pieces of context that motion depends on (Reduce Motion, and the ceremony
 * intensity in scope). All four are read from `shared/.../design/generated/Tokens.kt`.
 *
 * ## Dark first
 *
 * `DESIGN.md` §5.1 is unusually blunt about this: dark mode is **not a variant here, it is the
 * primary mode**, because the app's most important hour is 2–4am. Both palettes are authored in
 * the token source with identical key sets and a build-time parity gate; neither is derived from
 * the other, and this file performs no inversion, no lightening and no mixing. It selects a
 * palette. That is all a theme is allowed to do in this product.
 *
 * The device's own setting still decides which of the two is shown — a person who runs their
 * phone in light mode gets the authored light palette, not a dark app. "Dark is primary" is a
 * statement about which one was designed first and which one the product is *for*.
 *
 * ## Material
 *
 * A [MaterialTheme] is installed underneath, with its colour scheme, typography and shapes all
 * replaced by this product's own. Material's defaults never render. This is not an endorsement
 * of Material components — `DESIGN.md` §1.2 argues against them, and the screens are built from
 * `BasicText` and `Box` — it is a guard: if anyone reaches for a Material text field, it arrives
 * in the warm palette rather than in Material's purple.
 */
@Composable
fun AvTheme(
    mode: AvMode = if (isSystemInDarkTheme()) AvMode.DARK else AvMode.LIGHT,
    reduceMotion: Boolean = rememberAvReduceMotion(),
    ceremonyIntensity: AvCeremonyIntensity = AvCeremony.default,
    content: @Composable () -> Unit,
) {
    val palette = AvColours.of(mode)
    val colorScheme = remember(mode) { palette.toMaterialColorScheme() }
    val typography = remember { avMaterialTypography() }
    val shapes = remember { avMaterialShapes() }

    CompositionLocalProvider(
        LocalAvPalette provides palette,
        LocalAvMode provides mode,
        LocalAvReduceMotion provides reduceMotion,
        LocalAvCeremonyIntensity provides ceremonyIntensity,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}

/**
 * The theme's values, read from inside a composition.
 *
 * Named `AvTheme` to match the composable above — Kotlin lets an object and a function share a
 * name, and it is the convention Compose themes already use, so `AvTheme.colours.ink` reads the
 * way `MaterialTheme.colorScheme.onSurface` does.
 */
object AvTheme {

    /**
     * The active palette — the whole thing, not a handful of roles.
     *
     * Returning [AvPalette] rather than individual colours is deliberate: there is no fallback
     * mode to fall back to, both palettes carry identical keys by build-time gate, and a caller
     * that can see every key can never reach for one that does not exist in the other mode.
     */
    val colours: AvPalette
        @Composable @ReadOnlyComposable get() = LocalAvPalette.current

    /** Which palette is showing, for the rare decision that has to branch. */
    val mode: AvMode
        @Composable @ReadOnlyComposable get() = LocalAvMode.current

    /** The resolved type scale. Every string in the app is styled from here. */
    val type: AvTypography get() = AvTypography

    /** Corner radii. */
    val shapes: AvShapes get() = AvShapes

    /** Padding and gaps. Never heights — see the note on [AvShapes]. */
    val space: AvSpace get() = AvSpace

    /** The authored springs. */
    val motion: AvMotion get() = AvMotion

    /** Whether the reader has asked for less movement (`DESIGN.md` §6, §11). */
    val reduceMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalAvReduceMotion.current

    /** The ceremony intensity in scope (`DESIGN.md` §7.1). */
    val ceremonyIntensity: AvCeremonyIntensity
        @Composable @ReadOnlyComposable get() = LocalAvCeremonyIntensity.current

    /** The composition locals, exposed for a preview or a test that needs to override one. */
    val locals: List<ProvidableCompositionLocal<*>>
        get() = listOf(LocalAvPalette, LocalAvMode, LocalAvReduceMotion, LocalAvCeremonyIntensity)
}

/**
 * Material's typography, filled in from this product's scale.
 *
 * The mapping is coarse on purpose. Material has thirteen roles built around a display/headline/
 * title/body/label hierarchy that this product does not have — there are no headlines here, only
 * a message, some prose, and a little UI text. Rather than invent nine new type tokens to fill
 * Material's shape, every role is pointed at the nearest authored token. A Material component
 * therefore inherits correct type, and nothing new was designed to make that true.
 */
private fun avMaterialTypography(): androidx.compose.material3.Typography {
    val message: TextStyle = AvTypography.message
    val title: TextStyle = AvTypography.title
    val prose: TextStyle = AvTypography.prose
    val uiLarge: TextStyle = AvTypography.uiLarge
    val uiBase: TextStyle = AvTypography.uiBase
    val uiSmall: TextStyle = AvTypography.uiSmall
    val eyebrow: TextStyle = AvTypography.eyebrow

    return androidx.compose.material3.Typography(
        displayLarge = message,
        displayMedium = message,
        displaySmall = message,
        headlineLarge = title,
        headlineMedium = title,
        headlineSmall = title,
        titleLarge = title,
        titleMedium = title,
        titleSmall = uiLarge,
        bodyLarge = prose,
        bodyMedium = uiBase,
        bodySmall = uiSmall,
        labelLarge = uiBase,
        labelMedium = uiSmall,
        labelSmall = eyebrow,
    )
}

/** Material's three shape buckets, filled from the authored radii. */
private fun avMaterialShapes(): androidx.compose.material3.Shapes {
    val input = AvShapes.input
    return androidx.compose.material3.Shapes(
        extraSmall = input,
        small = input,
        medium = AvShapes.row,
        large = AvShapes.card,
        extraLarge = AvShapes.widget,
    )
}
