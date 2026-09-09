package com.example.vault.android.design

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.vault.shared.design.generated.AvColor
import com.example.vault.shared.design.generated.AvColours
import com.example.vault.shared.design.generated.AvMode
import com.example.vault.shared.design.generated.AvPalette

/**
 * Colour, converted from the generated tokens and from nowhere else.
 *
 * `shared/.../design/generated/Tokens.kt` carries both palettes as packed ARGB in an [AvColor]
 * value class, deliberately free of Compose types — `:shared` is also consumed by host tests and
 * must never depend on Compose (`DESIGN.md` §12). **This file is the entire conversion.** If a
 * hex literal appears anywhere else in the Android app, that is a bug: the design system has
 * three build-time gates (key parity, no colour maths, WCAG AA) and a hand-written colour walks
 * around all three.
 *
 * ## Dark is the primary mode
 *
 * `DESIGN.md` §5.1: dark is not a variant, it is the mode this product is *for* — its most
 * important hour is 2–4am. Both palettes are authored separately with identical key sets, and
 * neither is computed from the other. Nothing here inverts, lightens, darkens or mixes; the only
 * operation performed on a token is unpacking its bytes.
 */

/** Packed ARGB → Compose. The only place this conversion happens. */
fun AvColor.toColor(): Color = Color(argb.toInt())

/**
 * The active palette.
 *
 * `static` rather than a plain `compositionLocalOf` because the palette changes at most once in
 * a session (a system theme flip) and reading it must not add a subscription to every text node
 * in a message.
 *
 * The default is the DARK palette. A composable that somehow renders outside [AvTheme] then
 * shows the room this product actually lives in rather than a bright flash.
 */
val LocalAvPalette = staticCompositionLocalOf { AvColours.dark }

/** The active mode, for the rare decision that needs to branch rather than read a token. */
val LocalAvMode = staticCompositionLocalOf { AvMode.DARK }

@Composable
@ReadOnlyComposable
internal fun avPaletteFor(mode: AvMode): AvPalette = AvColours.of(mode)

/**
 * The generated palette, expressed as a Material colour scheme.
 *
 * ## Why this exists at all
 *
 * Material3 is on the classpath so that a screen can reach for a text field or a bottom sheet
 * without a build change. Any such component reads `MaterialTheme.colorScheme`, and if that is
 * left at Material's default the component arrives in Material's purple — a cold, saturated hue
 * dropped into a warm room. `DESIGN.md` §1.2: anything that draws attention to the container
 * subtracts from the product.
 *
 * So the default scheme is **replaced wholesale**. Every value below comes from an [AvPalette]
 * key; not one is a Material default and not one is computed.
 *
 * ## The mapping, and why the odd ones are what they are
 *
 * - Material's *primary* is the app's dominant brand colour. Ours is `accent`, and `DESIGN.md`
 *   §5 says the accent appears essentially only during the ceremony — so a Material component
 *   tinted "primary" is already a smell. It is mapped honestly rather than left wrong.
 * - `surfaceTint` is Material's elevation-tint overlay. It is set to `surface`, which makes the
 *   overlay a no-op: elevation in this product is a *shadow and an edge* (`DESIGN.md` §3), never
 *   a lighter fill.
 * - There is no error colour in the token set, and that is deliberate — this product has no red
 *   state. `error` therefore maps to `accentEmphasis`, the one colour that is allowed to raise
 *   its voice, and `onError` to its paired ink.
 *
 * The Material 3 *fixed* roles (`primaryFixed` and friends) are not mapped. They exist for
 * cross-surface colour continuity in adaptive layouts, no component in this app consumes them,
 * and inventing values for them would be colour maths by another name.
 */
internal fun AvPalette.toMaterialColorScheme(): ColorScheme =
    if (mode == AvMode.DARK) {
        darkColorScheme(
            primary = accent.toColor(),
            onPrimary = onAccent.toColor(),
            primaryContainer = accentEdge.toColor(),
            onPrimaryContainer = ink.toColor(),
            inversePrimary = accentEmphasis.toColor(),
            secondary = inkMuted.toColor(),
            onSecondary = ground.toColor(),
            secondaryContainer = surfaceSunken.toColor(),
            onSecondaryContainer = ink.toColor(),
            tertiary = inkDim.toColor(),
            onTertiary = ground.toColor(),
            tertiaryContainer = surfaceSunken.toColor(),
            onTertiaryContainer = inkMuted.toColor(),
            background = ground.toColor(),
            onBackground = ink.toColor(),
            surface = surface.toColor(),
            onSurface = ink.toColor(),
            surfaceVariant = surfaceSunken.toColor(),
            onSurfaceVariant = inkMuted.toColor(),
            surfaceTint = surface.toColor(),
            inverseSurface = ink.toColor(),
            inverseOnSurface = ground.toColor(),
            error = accentEmphasis.toColor(),
            onError = onAccent.toColor(),
            errorContainer = surfaceSunken.toColor(),
            onErrorContainer = accentEmphasis.toColor(),
            outline = edge.toColor(),
            outlineVariant = edgeSubtle.toColor(),
            scrim = scrim.toColor(),
            surfaceBright = surface.toColor(),
            surfaceDim = surfaceSunken.toColor(),
            surfaceContainer = surface.toColor(),
            surfaceContainerHigh = surface.toColor(),
            surfaceContainerHighest = surface.toColor(),
            surfaceContainerLow = surfaceSunken.toColor(),
            surfaceContainerLowest = ground.toColor(),
        )
    } else {
        lightColorScheme(
            primary = accent.toColor(),
            onPrimary = onAccent.toColor(),
            primaryContainer = accentEdge.toColor(),
            onPrimaryContainer = ink.toColor(),
            inversePrimary = accentEmphasis.toColor(),
            secondary = inkMuted.toColor(),
            onSecondary = ground.toColor(),
            secondaryContainer = surfaceSunken.toColor(),
            onSecondaryContainer = ink.toColor(),
            tertiary = inkDim.toColor(),
            onTertiary = ground.toColor(),
            tertiaryContainer = surfaceSunken.toColor(),
            onTertiaryContainer = inkMuted.toColor(),
            background = ground.toColor(),
            onBackground = ink.toColor(),
            surface = surface.toColor(),
            onSurface = ink.toColor(),
            surfaceVariant = surfaceSunken.toColor(),
            onSurfaceVariant = inkMuted.toColor(),
            surfaceTint = surface.toColor(),
            inverseSurface = ink.toColor(),
            inverseOnSurface = ground.toColor(),
            error = accentEmphasis.toColor(),
            onError = onAccent.toColor(),
            errorContainer = surfaceSunken.toColor(),
            onErrorContainer = accentEmphasis.toColor(),
            outline = edge.toColor(),
            outlineVariant = edgeSubtle.toColor(),
            scrim = scrim.toColor(),
            surfaceBright = surface.toColor(),
            surfaceDim = surfaceSunken.toColor(),
            surfaceContainer = surface.toColor(),
            surfaceContainerHigh = surface.toColor(),
            surfaceContainerHighest = surface.toColor(),
            surfaceContainerLow = surfaceSunken.toColor(),
            surfaceContainerLowest = ground.toColor(),
        )
    }
