package com.example.vault.android.ui.reveal

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `DESIGN.md` §13 is a constitution: *"No counters, streaks or badges. A number turns love into a
 * score."* The sealed line is the one string in this feature that carries a quantity, so this is
 * where that rule is enforced rather than reviewed.
 */
class RevealCopyTest {

    private val english = Locale.ENGLISH
    private val hindi: Locale = Locale.forLanguageTag("hi")

    private fun assertNoNumeral(text: String) {
        assertFalse(text.any(Char::isDigit), "a numeral appeared in the reveal: \"$text\"")
    }

    @Test
    fun `the sealed line names people and never counts them`() {
        val line = RevealCopy.sealedLine(listOf("Priya", "Arjun", "Sana"), 0, english)
        assertEquals("Priya, Arjun and Sana wrote something for you.", line)
        assertNoNumeral(line)
    }

    /** `design/Main.dc.html` — "Priya, Arjun, your mother and three others wrote something for you." */
    @Test
    fun `the others are a word, never a number`() {
        val line = RevealCopy.sealedLine(listOf("Priya", "Arjun", "your mother"), 3, english)
        assertEquals("Priya, Arjun, your mother and three others wrote something for you.", line)
        assertNoNumeral(line)
    }

    @Test
    fun `one other is singular`() {
        val line = RevealCopy.sealedLine(listOf("Priya"), 1, english)
        assertEquals("Priya and one other wrote something for you.", line)
    }

    /**
     * Past twelve the sentence stops carrying a quantity at all. An inventory of who loves you is
     * exactly the score §13 forbids.
     */
    @Test
    fun `past a dozen it stops being a quantity`() {
        val line = RevealCopy.sealedLine(listOf("Priya"), 40, english)
        assertTrue(line.contains("some others"), line)
        assertNoNumeral(line)
    }

    @Test
    fun `a reveal with no names still says something true`() {
        val line = RevealCopy.sealedLine(emptyList(), 5, english)
        assertEquals("Five people wrote something for you.", line)
        assertNoNumeral(line)
    }

    /**
     * `PROMPTS.md` §6.1 — the Hindi verb agrees with कुछ, an inanimate noun, never with the person
     * writing or the person reading. That is what lets one string be grammatical for any recipient
     * without storing a gender.
     */
    @Test
    fun `the hindi line agrees with the thing written, not with a person`() {
        val line = RevealCopy.sealedLine(listOf("प्रिया"), 2, hindi)
        assertTrue(line.contains("लिखा है"), line)
        assertTrue(line.contains("दो"), "the count is a Hindi word: $line")
        assertNoNumeral(line)
    }

    @Test
    fun `nothing the reveal says carries a numeral`() {
        listOf(
            RevealCopy.open(english),
            RevealCopy.advance(english),
            RevealCopy.settledTitle(english),
            RevealCopy.settledBody(english),
            RevealCopy.openVault(english),
            RevealCopy.soundLabel(true, english),
            RevealCopy.soundLabel(false, english),
            RevealCopy.someone(english),
            RevealCopy.settledTitle(hindi),
            RevealCopy.settledBody(hindi),
        ).forEach(::assertNoNumeral)
    }

    /** The em-dashes are part of the attribution, not a decorative divider. */
    @Test
    fun `attribution keeps the artboard's rule`() {
        assertEquals("—— Priya", RevealCopy.attribution("Priya"))
    }
}
