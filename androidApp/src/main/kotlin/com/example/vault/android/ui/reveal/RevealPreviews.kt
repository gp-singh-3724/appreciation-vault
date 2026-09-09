package com.example.vault.android.ui.reveal

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.vault.android.ui.support.VaultTheme
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag

/**
 * The reveal, at 100% and at 200% text scale, in both modes — the same convention
 * `ui.preview.Previews` holds every other screen to.
 *
 * The 200% variant is not a nicety. `DESIGN.md` §11: contributors skew old, large type is a core
 * case rather than an edge one, and a fixed-height card clips silently — it looks right on the
 * developer's device and breaks on the reader's. The stack is a [androidx.compose.foundation.layout.Box]
 * of content-sized cards precisely so that at 200% the card grows and the screen scrolls.
 *
 * A preview renders the **sealed** state, which is the one `design/Main.dc.html` draws and the one
 * that exists before anybody touches anything. The phases after it are covered by
 * `RevealCeremonyTest`, which needs no frame clock.
 *
 * The sample text is the artboard's own, including its Devanagari card — the case that proves the
 * face is chosen by the script the message is in rather than by the UI locale (§4.1).
 */

private const val PHONE_WIDTH = 390
private const val PHONE_HEIGHT = 844
private const val NIGHT = Configuration.UI_MODE_NIGHT_YES
private const val DAY = Configuration.UI_MODE_NIGHT_NO

private fun message(
    id: String,
    what: String,
    why: String = "",
    author: String,
    lang: LanguageTag = LanguageTag.EN,
) = RevealMessage(
    itemId = ItemId(id),
    whatHappened = what,
    whyItMattered = why,
    bodyLang = lang,
    authorName = author,
    dateLabel = "March 2024",
)

private val SAMPLE = RevealPayload(
    recipientName = "Ananya",
    occasion = "birthday",
    occasionDateLabel = "14 March",
    namedContributors = listOf("Priya", "Arjun", "your mother"),
    otherContributors = 3,
    messages = listOf(
        message(
            id = "1",
            what = "When my dad was in hospital you drove four hours and sat with me and " +
                "didn't say anything.",
            why = "That was the right thing, and I have never told you so.",
            author = "Priya",
        ),
        message(
            id = "2",
            what = "You told me to apply for it anyway. Twice. I had already decided not to.",
            why = "I got it in the end, and I don't think you know that was you.",
            author = "Arjun",
        ),
        message(
            id = "3",
            what = "तुम बचपन में भी हार नहीं मानती थीं।",
            why = "वो आज भी नहीं बदला।",
            author = "माँ",
            lang = LanguageTag("hi"),
        ),
    ),
)

@Preview(name = "Reveal · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun RevealDark() = VaultTheme { RevealScreen(payload = SAMPLE) }

@Preview(name = "Reveal · light", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = DAY)
@Composable
private fun RevealLight() = VaultTheme { RevealScreen(payload = SAMPLE) }

@Preview(
    name = "Reveal · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun RevealHuge() = VaultTheme { RevealScreen(payload = SAMPLE) }

/** One card on its own, so the message, the attribution and the date can be judged in isolation. */
@Preview(name = "Reveal card · dark", widthDp = PHONE_WIDTH, uiMode = NIGHT)
@Composable
private fun RevealCardDark() = VaultTheme {
    RevealCard(message = SAMPLE.messages.first(), current = true)
}

@Preview(name = "Reveal card · Devanagari", widthDp = PHONE_WIDTH, uiMode = NIGHT)
@Composable
private fun RevealCardIndic() = VaultTheme {
    RevealCard(message = SAMPLE.messages.last(), current = true)
}
