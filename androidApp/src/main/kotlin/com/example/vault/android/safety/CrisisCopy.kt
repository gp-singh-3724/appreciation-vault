package com.example.vault.android.safety

/**
 * The words on the crisis screen, and the one line that leads to it.
 *
 * **Why these live in Kotlin and not in `res/values/strings.xml`.** They should end up there, and
 * a `TODO` at the bottom of this file says so. Two reasons they start here:
 *
 *  · the `androidApp` res tree is outside this area's write boundary in M3, and a string that
 *    exists in only one of two places is worse than one that exists honestly in the wrong place.
 *  · This is the most carefully-worded text in the app after the prompt anchors, and it wants to
 *    sit next to [CrisisDirectory]'s verification banner, where a reviewer reading one reads the
 *    other. Translation of *these* strings is not a localisation ticket; it is a duty-of-care
 *    ticket.
 *
 * **The register, and why it is this narrow.** `STRATEGY.md` §4.2: *quiet, not alarming, never a
 * banner*. `DESIGN.md` §8 puts this one tap from the moment-of-need screen and nowhere else.
 * So every line below obeys four rules:
 *
 *  1. **No urgency.** No "immediately", no "right now" imperative, no exclamation.
 *  2. **No diagnosis.** The screen never names what it thinks is happening to the reader.
 *  3. **No permission-seeking.** "You do not need to be in crisis to call" is load-bearing — the
 *     largest failure of screens like this is that people rule themselves out of them.
 *  4. **No numbers as scores.** `DESIGN.md` §13 applies here as everywhere. A phone number is a
 *     phone number; there is no count of resources, no "3 helplines available".
 */
enum class CrisisLanguage(val tag: String) {
    EN("en"),
    HI("hi"),
    ;

    companion object {
        /**
         * Falls back to [EN] rather than to the device language, because a half-translated crisis
         * screen is worse than an English one: a reader who trusts a familiar script and then
         * hits an untranslated number field has been misled at the worst possible moment.
         *
         * Punjabi and Tamil are missing and that is a known gap, mirroring `DESIGN.md` §4.1's
         * note about the Gurmukhi and Tamil faces. Both are launch-market languages; neither
         * should ship machine-translated.
         */
        fun forTag(tag: String?): CrisisLanguage {
            val normalised = tag?.trim()?.lowercase()?.substringBefore('-').orEmpty()
            return entries.firstOrNull { it.tag == normalised } ?: EN
        }
    }
}

/** One language's worth of screen text. */
data class CrisisCopy(
    /** The single line on the moment-of-need screen. Matches `design/Moment.dc.html`. */
    val entryLead: String,
    /** The tappable half of [entryLead], underlined in the accent. */
    val entryLink: String,
    /** The crisis screen's own heading. */
    val title: String,
    /** One sentence under the heading. */
    val intro: String,
    /** The sentence that stops people ruling themselves out. */
    val reassurance: String,
    /** Rendered before the emergency number, as a closing line and never as a row. */
    val emergencyLead: String,
    /** The back affordance. */
    val back: String,
    /** Shown if no dialer, browser or messaging app exists to take the intent. */
    val cannotOpen: String,
) {
    /** "If someone is in danger right now, call 112." */
    fun emergencySentence(number: String): String = "$emergencyLead $number."

    companion object {

        private val en = CrisisCopy(
            entryLead = "If you want to talk to someone tonight —",
            entryLink = "here is who to call",
            title = "Who to call",
            intro = "These are free, confidential, and answered by people.",
            reassurance = "You do not have to be in crisis to call one. Most of the people who " +
                "ring are having an ordinary bad night.",
            emergencyLead = "If someone is in danger right now, call",
            back = "Back",
            cannotOpen = "This phone has nothing that can open that.",
        )

        /**
         * Hindi. **Needs a native speaker's read before release**, on the same pass that dials the
         * numbers. Register aimed at plain spoken Hindi rather than formal written Hindi: a person
         * at 3am should not have to parse a government notice.
         */
        private val hi = CrisisCopy(
            entryLead = "अगर आज रात किसी से बात करने का मन हो —",
            entryLink = "यहाँ किसे फ़ोन करें",
            title = "किसे फ़ोन करें",
            intro = "ये सब मुफ़्त हैं, बात गोपनीय रहती है, और फ़ोन कोई इंसान ही उठाता है।",
            reassurance = "फ़ोन करने के लिए हालत का बहुत बुरा होना ज़रूरी नहीं है। ज़्यादातर लोग " +
                "बस एक ख़राब दिन के बाद फ़ोन करते हैं।",
            emergencyLead = "अगर अभी किसी की जान ख़तरे में है, तो फ़ोन करें",
            back = "वापस",
            cannotOpen = "इस फ़ोन में इसे खोलने के लिए कुछ नहीं है।",
        )

        fun of(language: CrisisLanguage): CrisisCopy = when (language) {
            CrisisLanguage.EN -> en
            CrisisLanguage.HI -> hi
        }
    }
}

/*
 * TODO(i18n) — move every string above into res/values/strings.xml and res/values-hi/strings.xml
 *  once the res tree exists, keeping this file as the CrisisCopy shape only. Add pa and ta at the
 *  same time, with a native speaker, and never with machine translation: TECH.md §3.1 puts i18n
 *  on day one, and DESIGN.md §4.1 already flags Gurmukhi and Tamil as an open gap.
 */
