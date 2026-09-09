package com.example.vault.android.ui.reveal

import androidx.compose.runtime.Immutable
import com.example.vault.android.ui.model.PhotoRef
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag

/**
 * What the reveal is given to render.
 *
 * These are **view** shapes, not the schema, and they are the same narrow projection the web
 * reveal takes (`web/src/lib/components/reveal/types.ts`) so the two platforms cannot drift into
 * rendering different facts. Everything a reader has no use for is absent: no moderation state,
 * no author person id, no prompt id, no collection id.
 *
 * The host fills this from the local database — `collection` for the occasion and the reveal
 * date, `item` + `person` for the cards. Nothing on this screen reads a repository itself, which
 * is what makes the previews at the bottom of this package real renderings of a real state.
 */
@Immutable
data class RevealPayload(
    /** `PROMPTS.md` §5 — the recipient's real name. Never a pronoun, anywhere. */
    val recipientName: String,
    /** `collection.occasion`. Drives ceremony intensity through the tokens, and nothing else. */
    val occasion: String,
    /** Preformatted, e.g. "14 March". Null when there is no date to show. */
    val occasionDateLabel: String? = null,
    /**
     * Up to three contributor names for the sealed line. The rest are carried as a magnitude in
     * [otherContributors] and rendered only ever as a WORD — `DESIGN.md` §13 forbids the numeral.
     */
    val namedContributors: List<String> = emptyList(),
    val otherContributors: Int = 0,
    val messages: List<RevealMessage> = emptyList(),
    /** True once this reveal has been opened. The ceremony happens once (`ceremony.json`). */
    val alreadyOpened: Boolean = false,
)

/** One message, as the ceremony needs it. */
@Immutable
data class RevealMessage(
    val itemId: ItemId,
    /**
     * `Item.body`, kept as the two fields it was written in. `PROMPTS.md` §2 fixes the structure —
     * fact first, significance second — and `FEATURES.md` §3.1 says flattening it to one string
     * loses the scaffold the reader and the printed book both need.
     */
    val whatHappened: String,
    val whyItMattered: String,
    /** Picks the face by the script the message is in, never by the UI locale (`DESIGN.md` §4.1). */
    val bodyLang: LanguageTag,
    /** The contributor's display name, as they gave it. */
    val authorName: String?,
    /** Preformatted from `event_date` + `event_date_precision`, which only the writer knows. */
    val dateLabel: String? = null,
    /** Null is normal: a card is complete without its photo (`DESIGN.md` §10). */
    val photo: PhotoRef? = null,
)
