package com.example.vault

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `DESIGN.md` §13, enforced against what is actually on the glass.
 *
 * > **No counters, streaks or badges.** A number turns love into a score, and the moment someone
 * > reads their vault as a score the premise is dead. This is the easiest way to destroy this
 * > product, and every consumer design instinct pushes toward it.
 *
 * `VaultCopy`'s own KDoc says this is enforced in that file — every function there that takes a
 * quantity returns *words*. That is a good rule and it is not a test: it says nothing about a
 * screen that formats a number itself, about `"${cards.size}"` written inline, about a
 * `contentDescription` a screen reader hears, or about a `Voices` magnitude reaching a
 * `BasicText` by some route that never passes through `VaultCopy`. This walks the rendered
 * semantics tree of every built screen instead, so the rule is checked where it can actually be
 * broken.
 *
 * All four semantics properties are read — text, editable text, content description and state
 * description — because §13 is not a rule about pixels. A count announced to a TalkBack user is
 * the same count.
 */
@RunWith(AndroidJUnit4::class)
class NoBareCountAnywhereTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun noScreenRendersACountABadgeOrAnUnreadDot() {
        val violations = mutableListOf<String>()

        compose.eachSurface { surface ->
            val nodes = compose.everyNode()
            // Where the owner types. Collected first, because whether a numeral is a score
            // depends on what is drawing it — see `offenceIn`'s `typedInto`.
            val inputs: List<Rect> = nodes.filter { it.isTextInput() }.map { it.boundsInWindow }

            for (node in nodes) {
                // Overlapping, not contained. A `BasicTextField`'s placeholder is a sibling drawn
                // *behind* the field rather than a child of it (`AuthPrimitives.QuietTextField`),
                // so the two are two boxes in the same place — and at 200% a hint that wraps is
                // taller than the single-line field it sits on, which containment would stop
                // recognising. Both of this app's fields fill the width of their screen and put
                // their label and hint outside the box (`QuietTextField`, `ComposeItemScreen
                // .VaultField`), so nothing unrelated shares the rectangle.
                val typedInto = node.isTextInput() ||
                    inputs.any { it.overlaps(node.boundsInWindow) }
                for (spoken in node.spokenAndPrinted()) {
                    val offence = offenceIn(spoken, typedInto) ?: continue
                    violations += "${surface.name}: $offence in \"$spoken\""
                }
            }
        }

        if (violations.isNotEmpty()) {
            throw AssertionError(
                "DESIGN.md §13 forbids counters, badges and unread dots. Found " +
                    "${violations.size}:\n" + violations.joinToString("\n") { "  · $it" },
            )
        }
    }
}

/**
 * What is wrong with this string, or null if nothing is.
 *
 * Deliberately narrow. The rule is *"no counters, streaks or badges"*, not "no digits" — this
 * product prints dates and telephone numbers, and both are facts rather than scores. So:
 *
 * - **a bare numeral is a count**, with two carve-outs below;
 * - **"three of seventeen" is fine and "3 of 17" is not** — `VaultCopy.position` spells the
 *   reader's place out in words precisely so TalkBack never announces an ordinal pair, and a
 *   numeric one appearing anywhere means something bypassed it;
 * - **a quantified noun** — "6 new", "2 unread", "4 messages" — is a count wearing a label;
 * - **the vocabulary itself** — streak, badge, unread, unseen — has no honest use in this
 *   product. A red dot is drawn, not written, so what is checkable in a semantics tree is the
 *   word a screen reader would say for one.
 *
 * @param typedInto whether this string is being drawn on a text input: the field's own value, or
 *   the hint sitting behind it. A digit there is not the app scoring anything — it is what the
 *   owner is typing, or the shape of what to type. The sign-in code field is the case that
 *   exists: it takes six digits, `strings.xml` hints them as "000000", and `AuthScreen` filters
 *   the value down to digits on the way in, so both the hint and the value are bare numerals by
 *   design. This is decided structurally — by what is drawing the string, from the semantics
 *   tree — and not by making [BARE_NUMERAL] kinder or by listing "000000" somewhere: a bare "6"
 *   an inch below the field is still a count, and so is every count on every other screen. It
 *   suppresses **only** the bare-numeral arm. "3 of 6" typed into a field is still a numeric
 *   position, "6 unread" is still a quantified noun, and "streak" is still "streak".
 */
private fun offenceIn(spoken: String, typedInto: Boolean = false): String? {
    val text = spoken.trim()
    if (text.isEmpty()) return null

    if (BARE_NUMERAL.matches(text) && !isDate(text) && !typedInto) return "a bare count"
    if (NUMERIC_POSITION.containsMatchIn(text)) return "a numeric position (VaultCopy.position)"
    if (QUANTIFIED.containsMatchIn(text)) return "a quantified noun"
    FORBIDDEN_WORDS.firstOrNull { text.contains(it, ignoreCase = true) }
        ?.let { return "the word \"$it\"" }

    return null
}

private val BARE_NUMERAL = Regex("""\d+""")

/** "3 of 17", "3/17" — the shape `VaultCopy.position` exists to avoid. */
private val NUMERIC_POSITION = Regex("""\b\d+\s*(of|/)\s*\d+\b""", RegexOption.IGNORE_CASE)

/**
 * A number in front of a noun this product would be scoring.
 *
 * Not every number-plus-noun: "4 hours" is inside a fixture message ("you drove four hours"
 * spelled out, but a contributor may well type the digit) and a message body is the one thing on
 * screen this app does not get to police. Only the nouns a counter would attach to.
 */
private val QUANTIFIED = Regex(
    """\b\d+\s+(new|unread|unseen|left|remaining|more|messages?|items?|people|voices?|""" +
        """days?\s+in\s+a\s+row)\b""",
    RegexOption.IGNORE_CASE,
)

private val FORBIDDEN_WORDS = listOf("streak", "unread", "unseen", "badge")

/**
 * The first carve-out: a **year**.
 *
 * `FEATURES.md` §3 keeps `event_date` separate from `created_at` — *"a moment I still think
 * about" has a when* — and `VaultCopy.occurredLabel` prints exactly the year when that is all the
 * precision there is, so `Fixtures.ownNote` renders a standalone "2023". A date is not a score,
 * and the range is tight enough that a tally could not hide in it: a vault holding 1900 of
 * anything is not the failure this test is for.
 */
private fun isDate(text: String): Boolean =
    text.length == 4 && text.toIntOrNull()?.let { it in 1900..2999 } == true

/**
 * Somewhere the owner types — the second carve-out's anchor.
 *
 * [SemanticsActions.SetText] rather than [androidx.compose.ui.semantics.SemanticsProperties
 * .EditableText], because the field advertises the action whether or not it currently holds a
 * value, and the empty field is exactly the state whose hint has to be recognised.
 */
private fun SemanticsNode.isTextInput(): Boolean =
    config.getOrNull(SemanticsActions.SetText) != null
