package com.example.vault.android.ui.support

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import com.example.vault.shared.design.generated.AvColor
import com.example.vault.shared.design.generated.AvPalette
import com.example.vault.shared.design.generated.AvTextStyle

// The ONLY file in ui/** that names the design package. Everything in these screens goes through
// the four functions below, so the screens depend on a surface of four symbols rather than
// scattering theme lookups across four hundred call sites.
import com.example.vault.android.design.AvCard
import com.example.vault.android.design.AvTheme
import com.example.vault.android.design.avText
import com.example.vault.android.design.toColor

/**
 * The active palette. Dark is the primary mode and both palettes are authored, never inverted
 * (`DESIGN.md` §5.1) — which is why this hands back the whole [AvPalette] rather than a handful
 * of colours: there is no fallback mode to fall back to, and no screen should be picking one.
 */
@Composable
@ReadOnlyComposable
fun palette(): AvPalette = AvTheme.colours

/**
 * A generated type token, resolved to a Compose [TextStyle] with the bundled face and a
 * *multiplier* line height. Never a fixed dp: Devanagari and Gurmukhi line boxes are taller than
 * Latin's, and a fixed value clips them (`DESIGN.md` §4.1).
 */
@Composable
@ReadOnlyComposable
fun style(token: AvTextStyle): TextStyle = avText(token)

/**
 * The one material (`DESIGN.md` §3). Edge and a tight shadow, no texture, and **no affordance
 * chrome**: nothing tappable is ever placed inside this.
 *
 * Padding is deliberately not passed: the artboards put a photo full-bleed against the card's
 * top edge and pad only the text block beneath it, so the padding belongs to the content.
 */
@Composable
fun VaultCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    AvCard(modifier = modifier, content = content)
}

/**
 * The theme, for previews and for any host that wants to wrap a single screen. The application
 * itself wraps once, in the activity.
 */
@Composable
fun VaultTheme(content: @Composable () -> Unit) {
    AvTheme { content() }
}

/** Packed ARGB → Compose, through the design package's single conversion. */
fun AvColor.c(): Color = toColor()
