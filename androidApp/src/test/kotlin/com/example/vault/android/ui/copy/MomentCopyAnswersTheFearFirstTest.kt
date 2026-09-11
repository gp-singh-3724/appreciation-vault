package com.example.vault.android.ui.copy

import com.example.vault.android.ui.model.Voices
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The order of the two sentences on the 3am screen.
 *
 * The solo-seeded vault — items in it, nobody else has written — is the one state
 * [VaultCopy.MOMENT_NOTHING_YET] is reachable in, on the screen `IDEA.md` §6.1 is written for, read
 * by the person `IDEA.md` §3 Problem 3 describes as *scanning for confirmation that they are not
 * valued*.
 *
 * It used to open with the absence: *"Nothing has been written for you yet. What you have added is
 * still here."* Both halves are true and the order is the defect. The first sentence after a
 * headline is the one that answers the fear — the principle `VaultUnavailableScreen` already
 * follows — and to somebody looking for evidence that nobody cares, an opening sentence beginning
 * with *Nothing* supplies it before the clause that would have softened it is read.
 *
 * The words themselves are a review's job. What is pinned here is the decision: what is there comes
 * first, the absence is still said, and neither half becomes a count.
 */
class MomentCopyAnswersTheFearFirstTest {

    private val line: String get() = VaultCopy.peopleHaveWritten(Voices(0))

    /** The first sentence, as a reader reaches it. */
    private val openingSentence: String
        get() = line.split(". ").first()

    private val absenceWords = listOf("nothing", "nobody", "no one", "not been", "none")

    @Test
    fun `the solo seeded vault is what this line is for`() {
        assertTrue(
            line == VaultCopy.MOMENT_NOTHING_YET,
            "Voices(0) is the only route to this sentence, and it has to be this one",
        )
    }

    @Test
    fun `the opening sentence is about what is there, not about what is missing`() {
        val opener = openingSentence.lowercase()
        assertFalse(
            absenceWords.any { opener.contains(it) },
            "the 3am screen opens by confirming the fear: \"$openingSentence\"",
        )
        assertTrue(
            opener.contains("kept") || opener.contains("here"),
            "the opening sentence has to name what the vault actually holds: \"$openingSentence\"",
        )
    }

    /**
     * The absence is still said. `DESIGN.md` §13 forbids re-engagement copy, not honesty — a screen
     * that silently implied somebody had written would be the worse failure.
     */
    @Test
    fun `the absence is still stated, second`() {
        val rest = line.removePrefix(openingSentence).lowercase()
        assertTrue(
            absenceWords.any { rest.contains(it) },
            "nobody having written yet is a true thing and must still be said: \"$line\"",
        )
    }

    /**
     * And it never becomes a count — in either direction.
     *
     * The rejected alternative was naming the people who wrote at low counts (*"Priya and
     * Arjun"*). That is a count spelled in identities; the switchover from names to a word is
     * itself the tell that something is being tallied; and a name on the entry screen is that
     * person's presence reaching the owner unasked with no control offered.
     */
    @Test
    fun `no rung of the ladder on this screen carries a numeral`() {
        for (magnitude in 0..40) {
            val said = VaultCopy.peopleHaveWritten(Voices(magnitude))
            assertFalse(
                said.any(Char::isDigit),
                "a numeral reached the 3am screen at magnitude $magnitude: \"$said\"",
            )
        }
    }
}
