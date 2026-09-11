package com.example.vault.android.ui.preview

import com.example.vault.VaultLoad
import com.example.vault.android.ui.model.CrisisResource
import com.example.vault.android.ui.model.OccurredOn
import com.example.vault.android.ui.model.PersonRow
import com.example.vault.android.ui.model.PhotoRef
import com.example.vault.android.ui.model.ReaderCard
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.model.Voices
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.Visibility

/**
 * The states the previews render.
 *
 * The message text is taken from `design/Main.dc.html`, including the Devanagari card, because
 * the type ramp has to be checked against real Indic text rather than against Latin lorem
 * (`DESIGN.md` §4.1 — Indic line boxes are taller and a card sized against English clips).
 */
object Fixtures {

    val photo = PhotoRef(
        mediaId = MediaId("media-preview-1"),
        aspectRatio = 16f / 10f,
        // Null on purpose: this is what the warm placeholder looks like while bytes are still
        // arriving, which is the state a preview should be showing.
        bitmap = null,
        description = "A photograph Priya attached to her message",
    )

    val tallScreenshot = PhotoRef(
        mediaId = MediaId("media-preview-2"),
        aspectRatio = 0.46f,
        bitmap = null,
        description = "A screenshot of a message from Dev",
    )

    val priya = ReaderCard(
        itemId = ItemId("item-1"),
        type = ItemType.APPRECIATION,
        body = ItemBody(
            whatHappened = "When my dad was in hospital you drove four hours and sat with me " +
                "and didn't say anything,",
            whyItMattered = "and that was the right thing.",
        ),
        bodyLang = LanguageTag.EN,
        authoredByOwner = false,
        attribution = "Priya",
        occurredOn = OccurredOn(CalendarDate(2024, 3, 1), EventDatePrecision.MONTH),
        photo = photo,
        authorPersonId = PersonId("person-1"),
    )

    val arjun = ReaderCard(
        itemId = ItemId("item-2"),
        type = ItemType.APPRECIATION,
        body = ItemBody(
            whatHappened = "You told me to apply for it anyway. Twice. I had already decided " +
                "not to.",
            whyItMattered = "I got it in the end, and I don't think you know that was you.",
        ),
        bodyLang = LanguageTag.EN,
        authoredByOwner = false,
        attribution = "Arjun",
        occurredOn = OccurredOn(CalendarDate(2024, 3, 1), EventDatePrecision.MONTH),
        photo = null,
        authorPersonId = PersonId("person-4"),
    )

    val maa = ReaderCard(
        itemId = ItemId("item-3"),
        type = ItemType.APPRECIATION,
        body = ItemBody(
            whatHappened = "तुम बचपन में भी हार नहीं मानती थीं।",
            whyItMattered = "वो आज भी नहीं बदला।",
        ),
        bodyLang = LanguageTag("hi"),
        authoredByOwner = false,
        attribution = "माँ",
        occurredOn = OccurredOn(CalendarDate(2024, 3, 1), EventDatePrecision.MONTH),
        photo = null,
        authorPersonId = PersonId("person-2"),
    )

    val ownNote = ReaderCard(
        itemId = ItemId("item-4"),
        type = ItemType.MILESTONE,
        body = ItemBody(
            whatHappened = "Finished the half marathon without walking any of it.",
            whyItMattered = "Two years ago I could not run to the end of the road.",
        ),
        bodyLang = LanguageTag.EN,
        authoredByOwner = true,
        attribution = null,
        occurredOn = OccurredOn(CalendarDate(2023, 1, 1), EventDatePrecision.YEAR),
        photo = null,
    )

    val thread = ReaderThread(
        title = "Priya",
        fromPerson = "Priya",
        cards = listOf(priya, arjun, maa, ownNote),
    )

    val singleCardThread = ReaderThread(title = null, cards = listOf(priya))

    val people = listOf(
        PersonRow(
            personId = PersonId("person-1"),
            displayName = "Priya",
            kind = RelationshipKind.CONTRIBUTOR,
            state = RelationshipState.ACTIVE,
            surfaceableUnprompted = true,
            visibility = Visibility.NORMAL,
        ),
        PersonRow(
            personId = PersonId("person-2"),
            displayName = "माँ",
            kind = RelationshipKind.CONTRIBUTOR,
            state = RelationshipState.DECEASED,
            surfaceableUnprompted = false,
            visibility = Visibility.NORMAL,
        ),
        PersonRow(
            personId = PersonId("person-3"),
            displayName = "Dev",
            kind = RelationshipKind.CONTRIBUTOR,
            state = RelationshipState.ARCHIVED,
            surfaceableUnprompted = false,
            visibility = Visibility.ARCHIVED,
        ),
    )

    /** The one that matters most: a person who has died, opted out of unprompted surfacing. */
    val bereaved = people[1]

    /**
     * Stand-ins, so the layout can be previewed without dragging the real directory into a
     * preview. The numbers that ship come from `safety.CrisisDirectory`, which carries the
     * verification banner; these are never rendered on a device.
     */
    val crisis: List<CrisisResource> = listOf(
        CrisisResource(
            name = "Tele-MANAS",
            description = "India's national mental health helpline, in many languages.",
            availability = "Any time, day or night",
            dial = "14416",
        ),
        // The long-number case, which is the one that goes wrong: `dial` is the `tel:` payload
        // and `reachDisplay` is what a person reads and what TalkBack says.
        CrisisResource(
            name = "The Trevor Project",
            description = "For young LGBTQ people, and for anyone who loves one.",
            availability = "Any time, day or night",
            dial = "18664887386",
            reachDisplay = "1-866-488-7386",
        ),
        CrisisResource(
            name = "Shout",
            description = "If talking out loud is too much, this one is by text.",
            availability = "Any time, day or night",
            sms = "85258",
        ),
        CrisisResource(
            name = "Find a Helpline",
            description = "Free helplines in almost every country, wherever you are.",
            availability = "Opens in your browser",
            url = "https://findahelpline.com",
        ),
    )

    /** The database answered and there is nothing. Not the same state as [unread]. */
    val empty = VaultContent(load = VaultLoad.EMPTY, voices = Voices(0))

    /**
     * The first second or three of a cold start: nothing has been read yet.
     *
     * A fixture for it exists because it is a state a screen has to render and got wrong for a
     * long time — it is not "empty with the data missing", it is the quiet ground.
     */
    val unread = VaultContent(load = VaultLoad.UNKNOWN, voices = Voices(0))

    val seeded = VaultContent(
        load = VaultLoad.HAS_ITEMS,
        voices = Voices(6),
        thread = thread,
        people = people,
        crisisResources = crisis,
    )
}
