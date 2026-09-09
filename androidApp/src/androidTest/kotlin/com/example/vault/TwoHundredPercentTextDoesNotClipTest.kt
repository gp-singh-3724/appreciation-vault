package com.example.vault

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.ui.empty.EmptyStateScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `DESIGN.md` §11, on a device, at the scale it names.
 *
 * > **200% text scaling must not clip.** This is where card metaphors break: a fixed-height card
 * > with scaled text overflows. **Cards are content-sized from the first commit.** Retrofitting
 * > this means rewriting every layout.
 *
 * And §11's first line is why it is not an edge case: *"Contributors skew old — grandparents
 * writing for grandchildren. This is a core audience."*
 *
 * ## Why this cannot be a JVM test
 *
 * Text scaling is a `Density`, and clipping is a fact about a laid-out `TextLayoutResult` — both
 * of which exist only once something has measured. A unit test can assert that a modifier says
 * `heightIn(min = …)` rather than `height(…)`; it cannot assert that the sentence inside fits,
 * which is the thing that actually goes wrong. Nor can it see a `Row` whose fixed-size sibling
 * squeezes a label until it ellipsises, which is the same failure one layer out.
 *
 * ## What "clipped" means here
 *
 * [androidx.compose.ui.text.TextLayoutResult.hasVisualOverflow] — set by the text layout itself
 * when the laid-out text did not fit the constraints it was given. That is the honest signal:
 * measuring bounds instead only finds overflow that *escapes* the parent, and clipped text does
 * not escape anything. Escaping is checked too, but only horizontally: every screen in this app
 * is a `VaultScreen`, which scrolls vertically on purpose, so a screen growing taller than the
 * window at 200% is the design working rather than failing.
 */
@RunWith(AndroidJUnit4::class)
class TwoHundredPercentTextDoesNotClipTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun everyScreenSurvivesA200PercentFontScale() {
        val clipped = mutableListOf<String>()

        compose.eachSurface(fontScale = LARGEST_SUPPORTED_SCALE) { surface ->
            val window = compose.onRoot().fetchSemanticsNode().boundsInWindow

            for (node in compose.everyNode()) {
                val texts = node.spokenAndPrinted()
                if (texts.isEmpty()) continue
                val what = texts.first().take(60)

                node.textLayout()?.let { layout ->
                    if (layout.hasVisualOverflow) {
                        clipped += "${surface.name}: \"$what\" overflows its own layout " +
                            "(${layout.size.width}x${layout.size.height})"
                    }
                }

                val bounds = node.boundsInWindow
                // A node scrolled entirely out of view reports nothing; there is no clipping to
                // find in a rectangle with no area.
                if (bounds.width <= 0f || bounds.height <= 0f) continue
                if (bounds.left < window.left - TOLERANCE_PX ||
                    bounds.right > window.right + TOLERANCE_PX
                ) {
                    clipped += "${surface.name}: \"$what\" runs off the side of the window " +
                        "(${bounds.describe()} against ${window.describe()})"
                }
            }
        }

        if (clipped.isNotEmpty()) {
            throw AssertionError(
                "DESIGN.md §11: layout must not clip at 200% text scale. " +
                    "${clipped.size} clipped:\n" + clipped.joinToString("\n") { "  · $it" },
            )
        }
    }

    /**
     * A sanity check on the check.
     *
     * The assertion above passes trivially if the scale never reaches the composition — a
     * `CompositionLocalProvider` in the wrong place, a screen that resolves its own `Density`, a
     * future `AvType` that emits `dp` instead of `sp`. So: the same screen, twice, and the type
     * has to actually be bigger the second time. Without this, a green run above would prove
     * nothing at all.
     */
    @Test
    fun theFontScaleActuallyReachesTheType() {
        val scale = mutableStateOf(1f)

        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, scale.value),
            ) {
                // The empty state, because it is the screen `DESIGN.md` §8.1 calls the most
                // important in the app and the one whose rows carry the smallest type.
                Surface("EmptyState") {
                    EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = {})
                }.Render()
            }
        }

        fun tallestLineHeight(): Int {
            compose.waitForIdle()
            return compose.everyNode()
                .mapNotNull { it.textLayout() }
                .maxOfOrNull { it.size.height } ?: 0
        }

        val atOne = tallestLineHeight()
        compose.runOnUiThread { scale.value = LARGEST_SUPPORTED_SCALE }
        val atTwo = tallestLineHeight()

        if (atOne <= 0 || atTwo <= atOne) {
            throw AssertionError(
                "The font scale is not reaching the type: the tallest text laid out to " +
                    "${atOne}px at 1.0 and ${atTwo}px at $LARGEST_SUPPORTED_SCALE. The clipping " +
                    "assertion in this class would therefore be proving nothing.",
            )
        }
    }
}

/**
 * 200%, which `DESIGN.md` §11 names outright.
 *
 * Android's own slider stops at 2.0 on the settings screen and goes past it under
 * accessibility's font-size preference; 2.0 is the number the brief commits to and the number a
 * regression would first be seen at.
 */
private const val LARGEST_SUPPORTED_SCALE = 2.0f

/** One physical pixel of slack, so a sub-pixel rounding at the gutter is not a bug report. */
private const val TOLERANCE_PX = 1.0f
