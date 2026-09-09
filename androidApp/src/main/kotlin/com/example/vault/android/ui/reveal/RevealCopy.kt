package com.example.vault.android.ui.reveal

import java.util.Locale

/**
 * The words the reveal says.
 *
 * ── WHY THIS IS NOT IN `VaultCopy` OR IN `strings.xml` ──
 *
 * It is the same choice `web/src/lib/components/reveal/copy.ts` made, for the same reason: these
 * strings belong to one feature being built alongside several others, and a single shared copy
 * file is where two concurrent edits collide. The keys below are named exactly as they should be
 * when the app's copy layer moves to the `strings.xml` resources; that move is mechanical and
 * changes no behaviour.
 *
 * ── THE TWO RULES THESE STRINGS OBEY ──
 *
 * 1. **No numerals.** `DESIGN.md` §13: *"a number turns love into a score."* `"6 messages"` is
 *    forbidden; *"six people wrote something for you"* is fine, because it is a sentence rather
 *    than a score. Every quantity below is spelled as a word, and above twelve it stops being a
 *    quantity at all ("some others"). There is no numeral anywhere in this feature —
 *    `design/Main.dc.html` carries a `"1 of 6"` line under the stack marks and it is deliberately
 *    not built, on both platforms.
 *
 * 2. **Hindi verbs agree with an inanimate noun, never with the person.** `PROMPTS.md` §6.1 makes
 *    this a standing rule for every translated string in the product: it is what lets one string
 *    be grammatical for any recipient without storing a gender.
 *    - `…ने आपके लिए कुछ लिखा है` — लिखा agrees with कुछ, not with the writer.
 *    - `ये अब आपके हैं` — agrees with the messages, not the reader.
 *    Do not "improve" these into something that agrees with a person. They are the same drafts the
 *    web ships and carry the same standing note: reviewed by a native speaker before the pilot.
 */
object RevealCopy {

    fun open(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "खोलिए" else "Open"

    fun advance(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "अगला संदेश दिखाइए" else "Show the next message"

    fun settledTitle(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "ये अब आपके हैं।" else "These are yours now."

    fun settledBody(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) {
            "जब भी मन हो, ये यहीं मिलेंगे।"
        } else {
            "They will be here whenever you want them."
        }

    /** Reads as a state, not as a switch: `DESIGN.md` §1.2 — nothing shouts about the container. */
    fun soundLabel(enabled: Boolean, locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) {
            "आवाज़ · " + if (enabled) "चालू" else "बंद"
        } else {
            "Sound · " + if (enabled) "on" else "off"
        }

    /** Somewhere to go, never something to do. There is no call to action at the end of a reveal. */
    fun openVault(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "अपना वॉल्ट खोलिए" else "Open your vault"

    /** What a card without an author is attributed to. Never "anonymous", which sounds furtive. */
    fun someone(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "किसी ने" else "Someone"

    /** The em-dash rule from `design/Main.dc.html`. Part of the attribution, not a divider. */
    fun attribution(name: String): String = "—— $name"

    /**
     * The sealed line: who wrote, in words.
     *
     * `design/Main.dc.html` — *"Priya, Arjun, your mother and three others wrote something for
     * you."*
     */
    fun sealedLine(
        names: List<String>,
        otherCount: Int,
        locale: Locale = Locale.getDefault(),
    ): String {
        val hindi = isHindi(locale)
        val others = otherCount.coerceAtLeast(0)
        val list = joinNames(names, hindi, conjoin = others == 0)
        val word = numberWord(others, hindi)

        if (hindi) {
            if (names.isEmpty()) return "${word ?: "कई"} लोगों ने आपके लिए कुछ लिखा है।"
            if (others == 0) return "$list ने आपके लिए कुछ लिखा है।"
            val tail = if (word != null) "$word अन्य लोगों" else "कुछ अन्य लोगों"
            return "$list और $tail ने आपके लिए कुछ लिखा है।"
        }

        if (names.isEmpty()) {
            val many = word ?: "several"
            return many.replaceFirstChar { it.uppercase() } + " people wrote something for you."
        }
        if (others == 0) return "$list wrote something for you."
        val tail = if (word != null) {
            "$word ${if (others == 1) "other" else "others"}"
        } else {
            "some others"
        }
        return "$list and $tail wrote something for you."
    }

    // ---------------------------------------------------------------------------------------

    private fun isHindi(locale: Locale): Boolean = locale.language == "hi"

    /**
     * Counts as words, never as digits. The list stops at twelve on purpose: past that the
     * sentence reads as an inventory, and an inventory of who loves you is the score §13 forbids.
     */
    private val ENGLISH_NUMBERS = listOf(
        "zero", "one", "two", "three", "four", "five", "six",
        "seven", "eight", "nine", "ten", "eleven", "twelve",
    )

    private val HINDI_NUMBERS = listOf(
        "शून्य", "एक", "दो", "तीन", "चार", "पाँच", "छह",
        "सात", "आठ", "नौ", "दस", "ग्यारह", "बारह",
    )

    private fun numberWord(value: Int, hindi: Boolean): String? {
        val words = if (hindi) HINDI_NUMBERS else ENGLISH_NUMBERS
        return words.getOrNull(value)
    }

    /**
     * "Priya, Arjun and Sana" / "प्रिया, अर्जुन और साना".
     *
     * [conjoin] is false when an "and three others" clause follows, so the sentence reads as the
     * artboard has it rather than with two conjunctions in a row.
     */
    private fun joinNames(names: List<String>, hindi: Boolean, conjoin: Boolean): String {
        val and = if (hindi) "और" else "and"
        return when {
            names.isEmpty() -> ""
            names.size == 1 -> names.first()
            !conjoin -> names.joinToString(", ")
            else -> names.dropLast(1).joinToString(", ") + " $and " + names.last()
        }
    }
}
