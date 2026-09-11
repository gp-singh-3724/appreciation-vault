package com.example.vault.android.ui.copy

import com.example.vault.android.ui.model.OccurredOn
import com.example.vault.android.ui.model.Voices
import com.example.vault.shared.model.EventDatePrecision
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * Every word the screens say.
 *
 * Copy lives here rather than in `res/values/strings.xml` for one reason that matters: this
 * package is where the constitution is enforced. `DESIGN.md` §13 forbids a counter anywhere in
 * the product, and the only functions in this file that take a quantity return **words**. There
 * is no `Int.toString()` on a magnitude anywhere below, and adding one would be visible in a
 * diff of a single file.
 *
 * (`design/Main.dc.html` carries a `"1 of 6"` counter as a canvas placeholder. It is not built.
 * [position] is what ships.)
 *
 * ### Why this file did not move when the others did
 *
 * `AuthCopy`, `CrisisCopy` and the export screen's words are now in `res/values/strings.xml` and
 * `res/values-hi/strings.xml`, where `TECH.md` §3.1 wants them. This file has not followed yet,
 * and the reason is mechanical rather than principled: `stringResource` needs a composition, and
 * half of what is below — [peopleHaveWritten], [fromPerson], [position], [personState],
 * [occurredLabel] — is called from plain functions across a dozen files in other areas. Those
 * call sites have to take a `Context` first.
 *
 * The constitution survives that move intact, and the check above is what has to travel with it:
 * the quantity functions must keep returning **words** from a plural-free resource, never an
 * Android `<plurals>` fed an `Int`, which is a counter with a grammar rule wrapped round it.
 *
 * TODO(i18n) — move these into `res/values` and `res/values-hi` behind a `Context`-taking
 *  accessor, in the same pass that gives the quantity functions their locale. `DESIGN.md` §4.1
 *  and `TECH.md` §3.1 both apply; the Hindi needs a native speaker, never machine translation.
 */
object VaultCopy {

    // ── the empty state — DESIGN.md §8.1, design/Empty.dc.html ──────────────────────────────

    const val EMPTY_EYEBROW = "Your vault"
    const val EMPTY_HEADLINE = "There is nothing here yet."
    const val EMPTY_BODY =
        "Most people already have some of this saved somewhere. Start with what you have."

    const val EMPTY_PHOTO_LABEL = "Add a photo"
    const val EMPTY_PHOTO_SUB = "One that means something to you"
    const val EMPTY_SAVED_LABEL = "Save a message someone sent you"
    const val EMPTY_SAVED_SUB = "A screenshot, an email, a card"
    const val EMPTY_MILESTONE_LABEL = "Note something you did"
    const val EMPTY_MILESTONE_SUB = "Something you were proud of"

    const val EMPTY_WRITE_LABEL = "Write for someone else"
    const val EMPTY_WRITE_SUB = "Collect messages for their birthday"

    // ── add your own — design/AddYourOwn.dc.html ────────────────────────────────────────────

    const val ADD_EYEBROW = "Add to your vault"
    const val ADD_PHOTO_LABEL = "Photo"
    const val ADD_PHOTO_SUB = "From your camera roll"
    const val ADD_SAVED_LABEL = "Something someone sent you"
    const val ADD_SAVED_SUB = "A screenshot of a message or an email"
    const val ADD_NOTE_LABEL = "A note"
    const val ADD_NOTE_SUB = "Written by you, for you"
    const val ADD_MILESTONE_LABEL = "Something you did"
    const val ADD_MILESTONE_SUB = "A day worth keeping hold of"
    const val ADD_FOOTNOTE =
        "Anything you add stays yours alone. It sits behind what other people wrote, " +
            "never in front of it."

    // ── the composer ────────────────────────────────────────────────────────────────────────

    const val COMPOSE_SAVE = "Keep this"
    const val COMPOSE_CHOOSE_PHOTO = "Choose a photo"
    const val COMPOSE_REPLACE_PHOTO = "Choose a different photo"
    const val COMPOSE_REMOVE_PHOTO = "Remove this photo"
    const val COMPOSE_OPTIONAL = "You can leave this empty."

    const val COMPOSE_PHOTO_TITLE = "A photo"
    const val COMPOSE_PHOTO_WHAT = "What is this?"
    const val COMPOSE_PHOTO_WHY = "Why you kept it"

    const val COMPOSE_SAVED_TITLE = "Something someone sent you"
    const val COMPOSE_SAVED_WHO = "Who wrote it"
    const val COMPOSE_SAVED_WHO_HINT = "A name, so it reads as theirs and not as yours"
    const val COMPOSE_SAVED_WHAT = "What they said"
    const val COMPOSE_SAVED_WHY = "Why it stayed with you"
    const val COMPOSE_SAVED_NOTE =
        "These are their words, not yours. The vault keeps that difference, and their words " +
            "come first when something is shown to you."

    const val COMPOSE_NOTE_TITLE = "A note"
    const val COMPOSE_NOTE_WHAT = "What happened"
    const val COMPOSE_NOTE_WHY = "Why it mattered"

    const val COMPOSE_MILESTONE_TITLE = "Something you did"
    const val COMPOSE_MILESTONE_WHAT = "What you did"
    const val COMPOSE_MILESTONE_WHY = "Why it was hard, or why it counted"
    const val COMPOSE_MILESTONE_WHEN = "When"
    const val COMPOSE_MILESTONE_WHEN_HINT = "A year is enough. A month if you remember it."

    // ── "Keep this" did not, and the words are still here — FEATURES.md §3, TECH.md C3 ─────
    //
    // Rendered under the button, with the draft untouched above it. The one thing these may not
    // do is imply the words went anywhere: they did not, and the sentence says so first.

    const val COMPOSE_NOT_WRITTEN =
        "That could not be kept just now. Your words are still here — try again in a moment."
    const val COMPOSE_NOTHING_KEPT_PHOTO_LOST =
        "The photo could not be kept, and there was nothing else to keep. You can choose it again."
    const val COMPOSE_NOTHING_KEPT_EMPTY = "There is nothing here to keep yet."

    /** What a screen says about a failed keep. Only failures that left the draft on screen. */
    fun addFailure(failure: com.example.vault.AddFailure): String? = when (failure) {
        com.example.vault.AddFailure.NOT_WRITTEN -> COMPOSE_NOT_WRITTEN
        com.example.vault.AddFailure.NOTHING_KEPT_PHOTO_LOST -> COMPOSE_NOTHING_KEPT_PHOTO_LOST
        com.example.vault.AddFailure.NOTHING_KEPT_EMPTY -> COMPOSE_NOTHING_KEPT_EMPTY
        // The words were kept; only the picture did not make it. Not a composer sentence.
        com.example.vault.AddFailure.PHOTO_NOT_KEPT -> null
    }

    // ── the vault would not open — TECH.md C1, IDEA.md §6.1 ─────────────────────────────────
    //
    // No alarm register. The first sentence after the headline is always that nothing has been
    // removed, because the fear this screen has to answer is that it has.

    const val UNAVAILABLE_EYEBROW = "Your vault"
    const val UNAVAILABLE_HEADLINE = "Your vault would not open just now."
    const val UNAVAILABLE_NOTHING_REMOVED =
        "Nothing has been removed. Everything kept here is still on this phone."
    const val UNAVAILABLE_REASON_KEY =
        "This phone's secure storage did not answer. That usually clears on its own."
    const val UNAVAILABLE_REASON_STORAGE =
        "The vault file could not be read this time. It has not been changed. " +
            "If the phone is nearly full, freeing a little space is usually enough."
    const val UNAVAILABLE_REASON_NATIVE =
        "This copy of the app is missing a part it needs. Installing it again from the store " +
            "does not touch your vault."
    const val UNAVAILABLE_REASON_UNKNOWN = "Something on this phone got in the way this time."
    const val UNAVAILABLE_TRY_AGAIN = "Try again"
    const val UNAVAILABLE_TRY_AGAIN_SUB = "Most of the time, that is all it takes"
    const val UNAVAILABLE_EXPORT = "Keep a copy"
    const val UNAVAILABLE_EXPORT_SUB = "Whatever this phone can still read, saved where you choose"

    fun unavailableReason(failure: com.example.vault.VaultOpenFailure): String = when (failure) {
        com.example.vault.VaultOpenFailure.KEY_UNAVAILABLE -> UNAVAILABLE_REASON_KEY
        com.example.vault.VaultOpenFailure.STORAGE -> UNAVAILABLE_REASON_STORAGE
        com.example.vault.VaultOpenFailure.NATIVE_LIBRARY -> UNAVAILABLE_REASON_NATIVE
        com.example.vault.VaultOpenFailure.UNKNOWN -> UNAVAILABLE_REASON_UNKNOWN
    }

    // ── the reader — design/Reader.dc.html ──────────────────────────────────────────────────

    const val READER_BACK = "Back"
    const val READER_PREVIOUS = "The one before"
    const val READER_NEXT = "The next one"
    const val READER_OWN_WORDS = "You"
    const val READER_END = "That is all of them."
    const val READER_END_SUB = "They will be here whenever you want them."

    // ── the moment of need — design/Moment.dc.html ──────────────────────────────────────────

    const val MOMENT_READ_ONE = "Read one"
    const val MOMENT_ONE_AT_A_TIME = "One at a time. Nothing to scroll."
    /**
     * The sentence on the 3am screen when this vault has items and nobody else has written.
     *
     * **Two truths, and the order of them is the whole decision.** It is reachable in exactly one
     * state — a vault with something in it and no contributors, i.e. `FEATURES.md` §1.1's second
     * front door, the person who seeded it themselves — on the one screen `IDEA.md` §6.1 is
     * written for, read by the person `IDEA.md` §3 Problem 3 describes as *scanning for
     * confirmation that they are not valued*.
     *
     * It used to lead with the absence: *"Nothing has been written for you yet."* That is true,
     * and it is the worst available first sentence, because the first sentence after a headline is
     * the one that answers the fear — the principle this codebase already applies on
     * `VaultUnavailableScreen`, where the reassurance goes above the explanation. To somebody
     * already looking for evidence that nobody cares, leading with *nothing* supplies it, and the
     * clause that would have softened it arrives after the reader has stopped.
     *
     * So what is there goes first, in the owner's own terms — *what you kept* — and the absence
     * follows, stated plainly and without a nudge. `DESIGN.md` §13 forbids re-engagement copy:
     * there is no invitation to go and collect some, no hint that this is a state to fix, and no
     * count of what is missing.
     *
     * **Names are not an option at any count.** The alternative considered here was naming the
     * people who wrote once there were one or two of them — *"Priya and Arjun"* — and it is
     * rejected three times over: a name list at low counts is a count spelled in identities, the
     * switchover from names to a word is itself the tell that a number is being tracked, and a
     * name on the entry screen is that person's presence reaching the owner unasked with no
     * control offered, which is the exact thing `PersonControlsScreen` exists to put a choice in
     * front of.
     */
    const val MOMENT_NOTHING_YET =
        "What you kept is here. Nobody else has written yet."
    const val MOMENT_ADD = "Add to your vault"
    const val MOMENT_PEOPLE = "The people who wrote"

    // ── crisis resources — IDEA.md §6.1 ─────────────────────────────────────────────────────
    //
    // The prose on that screen is NOT here. It lives in `safety.CrisisCopy`, translated, beside
    // the directory's verification banner — translating those strings is a duty-of-care ticket,
    // not a localisation one, and they belong next to the numbers they introduce. What is left
    // below is the three verbs, which describe the row's affordance rather than the resource.

    const val CRISIS_CALL = "Call"
    const val CRISIS_TEXT = "Text"
    const val CRISIS_OPEN = "Open"

    // ── people — FEATURES.md §4.3, IDEA.md §6.2 ─────────────────────────────────────────────

    const val PEOPLE_EYEBROW = "The people who wrote"
    const val PEOPLE_LEAD =
        "Whatever you choose here, their words stay in your vault. Nothing is deleted and " +
            "nothing is lost."

    /**
     * What this screen says when the list is empty.
     *
     * [PEOPLE_LEAD] is a promise about other people's words — *"their words stay in your vault"*
     * — and reading it above no rows at all is a reassurance about something that does not
     * exist. The route here is not drawn while nobody has written (`MomentOfNeedScreen`), so the
     * only way to see this is the list emptying underneath somebody standing on it: a sync that
     * removed the last relationship, on the same screen where the person-controls step already
     * closes itself when its person goes away.
     *
     * A statement, not a nudge. `DESIGN.md` §13 forbids re-engagement copy, so this says what is
     * true and stops — no invitation to go and get some, no count of what is missing.
     */
    const val PEOPLE_NONE_YET = "Nobody has written yet. When somebody does, they will be here."

    const val PERSON_READ = "Read their words"

    const val PERSON_PLACEMENT_TITLE = "Where their words sit"
    const val PERSON_PLACEMENT_NORMAL = "In your vault"
    const val PERSON_PLACEMENT_NORMAL_SUB = "They come up as you read, like everyone else's."
    const val PERSON_PLACEMENT_ARCHIVED = "Set aside"
    const val PERSON_PLACEMENT_ARCHIVED_SUB =
        "Kept, but out of the way. You will only see them if you go looking."
    const val PERSON_PLACEMENT_HIDDEN = "Hidden for now"
    const val PERSON_PLACEMENT_HIDDEN_SUB =
        "Nothing of theirs appears anywhere until you change this. Still exported, still yours."

    const val PERSON_UNPROMPTED_TITLE = "Let their words reach you unasked"
    const val PERSON_UNPROMPTED_SUB =
        "When this is off, their words only ever appear because you opened them. Nothing from " +
            "them will arrive on its own."
    const val PERSON_UNPROMPTED_WHY =
        "Worth deciding deliberately for someone who has died, or someone you have stepped " +
            "away from. Arriving unannounced is the best thing this app does, or the worst, " +
            "and the difference is entirely whether you chose it."

    const val PERSON_BLOCKED_NOTE =
        "You blocked this person. Nothing of theirs is shown, surfaced, printed or exported."

    // ── blocking — FEATURES.md §4.6, Stage 1 ────────────────────────────────────────────────
    //
    // The last section of the person's controls, and the only irreversible thing in the app.
    //
    // It is deliberately the quietest thing on the screen: plain ink, no fill, no red, no warning
    // triangle. There is no danger colour in the generated palette and this is not the place to
    // invent one — a screen somebody reaches after a message from an abusive ex should not also be
    // shouting at them. Quiet, last, and behind a question.
    //
    // Note the ORDER against the three placement choices above it. "Hidden for now" is the
    // reversible answer and it comes first, by a long way; blocking is below a rule at the bottom
    // of the screen. Most people who get this far want the first one.

    const val PERSON_BLOCK_TITLE = "If they should not have sent it"
    const val PERSON_BLOCK = "Block this person"
    const val PERSON_BLOCK_SUB =
        "Nothing more can arrive from them, and what they wrote goes out of your vault."

    /** Asked with the name in it, because the answer is irreversible. */
    fun personBlockConfirm(name: String): String = "Block $name?"

    /**
     * What the block actually does, said before it happens and without a word of it untrue.
     *
     * Every clause here is a fact about `public.block_contributor`: it sets the state, it removes
     * the person's items through `app.remove_item` so real tombstones are issued, and it does both
     * under one vault lock. Nothing is sent to the blocked person — they have no account and no
     * channel — so that is said too, because it is the thing somebody frightened of retaliation
     * most needs to know and the thing they have no way to check.
     *
     * What it does NOT say is that anybody will look at it. Nothing in this build sends a report
     * to a human, and a sentence implying one would be the fabricated-provenance problem wearing a
     * safety label.
     */
    const val PERSON_BLOCK_BODY =
        "Everything they wrote is removed from your vault and from our servers, on every device " +
            "you use. Nothing is sent to them and they are not told. This cannot be undone from " +
            "here — if you only want their words out of the way, “Hidden for now” above does " +
            "that and keeps them."

    const val PERSON_BLOCK_DO = "Block and remove their words"
    const val PERSON_BLOCK_KEEP = "Leave things as they are"

    /**
     * The route from the reader's **ground** to the author's controls.
     *
     * Below the card, never on it (`DESIGN.md` §3: nothing is tappable inside the object itself).
     * The label names the choices rather than the person, so the row reads the same whoever wrote
     * the card and carries no judgement about why the owner tapped it.
     */
    const val READER_AUTHOR_CONTROLS = "Your choices about who wrote this"

    fun personState(state: com.example.vault.shared.model.RelationshipState): String? =
        when (state) {
            com.example.vault.shared.model.RelationshipState.ACTIVE -> null
            com.example.vault.shared.model.RelationshipState.ARCHIVED -> "Set aside"
            com.example.vault.shared.model.RelationshipState.DECEASED -> "No longer with us"
            com.example.vault.shared.model.RelationshipState.BLOCKED -> "Blocked"
        }

    // ── quantities, always as words ─────────────────────────────────────────────────────────

    /**
     * "Six people have written for you." — `design/Moment.dc.html`.
     *
     * Words, never a numeral. The brief on this is explicit and it is the single easiest way to
     * destroy the premise of the product.
     */
    fun peopleHaveWritten(voices: Voices): String = when {
        voices.isNone -> MOMENT_NOTHING_YET
        voices.isOne -> "One person has written for you."
        else -> "${capitalise(word(voices.magnitude))} people have written for you."
    }

    /** "Four from Priya" — the reader footer. */
    fun fromPerson(cards: Int, name: String): String =
        if (cards == 1) "One from $name" else "${capitalise(word(cards))} from $name"

    /**
     * Spoken position, for TalkBack. Words here too; there is no numeral in this product, and a
     * screen reader announcing "3 of 17" would reintroduce the score the whole design refuses.
     *
     * Past twenty the honest answer is that the reader is somewhere in a long thread, so it says
     * that rather than inventing an ordinal nobody can hold in their head anyway.
     */
    fun position(index: Int, total: Int): String = when {
        total <= 1 -> "The only one"
        total > ORDINALS.lastIndex -> "One of many"
        else -> "${capitalise(ordinal(index + 1))} of ${word(total)}"
    }

    /** Cardinals to twenty, then a word that is honest about not counting. */
    fun word(magnitude: Int): String = CARDINALS.getOrElse(magnitude) { "many" }

    fun ordinal(position: Int): String = ORDINALS.getOrElse(position) { "one of the later" }

    private val CARDINALS = listOf(
        "no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen",
        "eighteen", "nineteen", "twenty",
    )

    private val ORDINALS = listOf(
        "", "the first", "the second", "the third", "the fourth", "the fifth", "the sixth",
        "the seventh", "the eighth", "the ninth", "the tenth", "the eleventh", "the twelfth",
        "the thirteenth", "the fourteenth", "the fifteenth", "the sixteenth", "the seventeenth",
        "the eighteenth", "the nineteenth", "the twentieth",
    )

    private fun capitalise(text: String): String =
        if (text.isEmpty()) text else text[0].uppercaseChar() + text.substring(1)

    // ── dates ───────────────────────────────────────────────────────────────────────────────

    /**
     * A date is not a count. It is rendered at the precision it is actually known to, so an
     * `event_date` of "sometime in 2019" never prints as "1 January 2019".
     */
    fun occurredLabel(occurredOn: OccurredOn?, locale: Locale = Locale.getDefault()): String? {
        val on = occurredOn ?: return null
        val month = runCatching { Month.of(on.date.month).getDisplayName(TextStyle.FULL, locale) }
            .getOrNull()
        return when (on.precision) {
            EventDatePrecision.DAY -> month?.let { "${on.date.day} $it ${on.date.year}" }
            EventDatePrecision.MONTH -> month?.let { "$it ${on.date.year}" }
            EventDatePrecision.YEAR -> on.date.year.toString()
            EventDatePrecision.UNKNOWN -> null
        }
    }
}
