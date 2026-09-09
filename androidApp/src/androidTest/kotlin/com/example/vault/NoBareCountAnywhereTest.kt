package com.example.vault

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
            for (node in compose.everyNode()) {
                for (spoken in node.spokenAndPrinted()) {
                    val offence = offenceIn(spoken) ?: continue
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
 * - **a bare numeral is a count**, with one carve-out below;
 * - **"three of seventeen" is fine and "3 of 17" is not** — `VaultCopy.position` spells the
 *   reader's place out in words precisely so TalkBack never announces an ordinal pair, and a
 *   numeric one appearing anywhere means something bypassed it;
 * - **a quantified noun** — "6 new", "2 unread", "4 messages" — is a count wearing a label;
 * - **the vocabulary itself** — streak, badge, unread, unseen — has no honest use in this
 *   product. A red dot is drawn, not written, so what is checkable in a semantics tree is the
 *   word a screen reader would say for one.
 */
private fun offenceIn(spoken: String): String? {
    val text = spoken.trim()
    if (text.isEmpty()) return null

    if (BARE_NUMERAL.matches(text) && !isDate(text)) return "a bare count"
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
 * The one carve-out: a **year**.
 *
 * `FEATURES.md` §3 keeps `event_date` separate from `created_at` — *"a moment I still think
 * about" has a when* — and `VaultCopy.occurredLabel` prints exactly the year when that is all the
 * precision there is, so `Fixtures.ownNote` renders a standalone "2023". A date is not a score,
 * and the range is tight enough that a tally could not hide in it: a vault holding 1900 of
 * anything is not the failure this test is for.
 */
private fun isDate(text: String): Boolean =
    text.length == 4 && text.toIntOrNull()?.let { it in 1900..2999 } == true
