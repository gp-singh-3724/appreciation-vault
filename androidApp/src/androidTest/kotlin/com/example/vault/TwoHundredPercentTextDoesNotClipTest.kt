package com.example.vault

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.shared.design.generated.AvType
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
 * [clipping] — asked of each laid-out line against the space it was actually given: lines thrown
 * away by a `maxLines` cap, a paragraph taller than the height its node was constrained to, or a
 * glyph drawn outside the column the text was laid out into. That is the honest signal;
 * measuring bounds instead only finds overflow that *escapes* the parent, and clipped text does
 * not escape anything.
 *
 * Explicitly **not** [androidx.compose.ui.text.TextLayoutResult.hasVisualOverflow], which sounds
 * like exactly this question and answers a different one — it is true of every string narrower
 * than its column and false of the one run too wide to break. The KDoc on [clipping] carries the
 * measurements; [aDeliberatelyBrokenLayoutIsStillCaught] carries the proof that the replacement
 * still bites.
 *
 * Escaping is checked too, but only horizontally: every screen in this app is a `VaultScreen`,
 * which scrolls vertically on purpose, so a screen growing taller than the window at 200% is the
 * design working rather than failing.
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

                node.textLayout()?.clipping(TOLERANCE_PX)?.let { how ->
                    clipped += "${surface.name}: \"$what\" is cut off — $how"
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

    /**
     * The second sanity check on the check, and the one that stops it from being softened.
     *
     * A "nothing clipped" assertion is only worth the failures it is still capable of producing,
     * and the previous signal here — `TextLayoutResult.hasVisualOverflow` — was incapable of
     * producing the right ones: it fired on 61 of 126 healthy labels for being *narrower* than
     * their column, and would not have fired on a run too wide to break (see [clipping]). The
     * temptation, faced with 122 failures on a layout that reads perfectly at 200%, is to raise a
     * threshold until the noise stops. That deletes the guard.
     *
     * So: three layouts that `DESIGN.md` §11 names by name, built here on purpose, at the same
     * scale — a card pinned to a height, a label with a `maxLines` cap it cannot honour, and a
     * label squeezed by a fixed-size sibling until the letters no longer fit across. One for
     * each arm of [clipping], all three of which have to fire. If a future edit makes any of
     * them kinder, this fails first and says which.
     */
    @Test
    fun aDeliberatelyBrokenLayoutIsStillCaught() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, LARGEST_SUPPORTED_SCALE),
            ) {
                Surface("Deliberately broken") {
                    VaultScreen { _ ->
                        // §11's headline failure: "a fixed-height card with scaled text
                        // overflows". `height`, not `heightIn` — the thing AvCard refuses to
                        // offer and this test has to be able to see.
                        Box(Modifier.height(FIXED_HEIGHT_CARD)) {
                            VaultText(
                                text = A_REAL_SENTENCE,
                                token = AvType.message,
                                colour = Color.White,
                            )
                        }
                        // The same failure one layer out: a label capped at one line, which at
                        // 200% is a line it can no longer fit into.
                        VaultText(
                            text = A_REAL_SENTENCE,
                            token = AvType.uiLarge,
                            colour = Color.White,
                            maxLines = 1,
                        )
                        // And sideways: a column narrower than a single 200% letter, which is
                        // the shape of a row whose fixed-size sibling has eaten the label.
                        Box(Modifier.width(SQUEEZED_COLUMN)) {
                            VaultText(
                                text = A_REAL_SENTENCE,
                                token = AvType.uiLarge,
                                colour = Color.White,
                            )
                        }
                    }
                }.Render()
            }
        }
        compose.waitForIdle()

        val laidOut = compose.everyNode().mapNotNull { it.textLayout() }
        val caught = laidOut.map { it.clipping(TOLERANCE_PX) }

        if (caught.size != 3 || caught.any { it == null }) {
            throw AssertionError(
                "Three layouts that `DESIGN.md` §11 forbids — a fixed-height card, a one-line " +
                    "cap, and a column narrower than a letter — were composed at " +
                    "$LARGEST_SUPPORTED_SCALE, and the check reported $caught. Every one of " +
                    "them has to be caught, or a green run of " +
                    "everyScreenSurvivesA200PercentFontScale means nothing.",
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

/**
 * A card height, pinned — the thing `DESIGN.md` §11 forbids, built once here so
 * [TwoHundredPercentTextDoesNotClipTest.aDeliberatelyBrokenLayoutIsStillCaught] has something
 * genuinely broken to catch. Small enough that no font scale could make the sentence fit.
 */
private val FIXED_HEIGHT_CARD = 40.dp

/**
 * Narrower than one letter at 200%, so even breaking the text apart character by character
 * cannot make it fit — which is the only way text is genuinely cut off sideways.
 */
private val SQUEEZED_COLUMN = 4.dp

/** Long enough to wrap at any scale, short enough to read in a failure message. */
private const val A_REAL_SENTENCE =
    "When my dad was in hospital you drove four hours and sat with me."

/** One physical pixel of slack, so a sub-pixel rounding at the gutter is not a bug report. */
private const val TOLERANCE_PX = 1.0f
