package com.example.vault.buildlogic.tokens

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * WCAG 2.1 relative luminance and contrast ratio.
 *
 * This reads two authored colours and returns a number. It never returns a colour, and there is
 * no code path here that can produce one — see the resource list behind gate 2. DESIGN.md §5.2
 * says a warm low-contrast palette fails people silently; this is what makes it loud.
 */
internal object Contrast {

    private fun channel(v8: Int): Double {
        val c = v8 / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    fun relativeLuminance(s: Swatch): Double =
        0.2126 * channel(s.r) + 0.7152 * channel(s.g) + 0.0722 * channel(s.b)

    fun ratio(a: Swatch, b: Swatch): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}
