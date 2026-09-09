package com.example.vault.android.ui

import com.example.vault.android.ui.model.ReaderCard
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * The reader's half of the same bug `VaultContentLoadTest` pins on the vault.
 *
 * `VaultContent.thread` is one slot on the host. It is null before anything has been asked for,
 * and between two visits to the reader it still holds the card the **last** visit was served —
 * `AppVaultHost.askForOne` replaces it only when its queries come back. The screen used to render
 * that slot whatever state it was in, so a first arrival said *"That is all of them."* to somebody
 * who had just asked to be shown something, and a second arrival answered with the message it had
 * already shown.
 *
 * [answeredThread] is the rule that fixes it, and these are the four cases it has to get right.
 */
class ReaderArrivalTest {

    private fun thread(id: String) = ReaderThread(
        title = null,
        cards = listOf(
            ReaderCard(
                itemId = ItemId(id),
                type = ItemType.NOTE,
                body = null,
                bodyLang = LanguageTag("en"),
                authoredByOwner = true,
                attribution = null,
                occurredOn = null,
                photo = null,
            ),
        ),
    )

    /** Before the arrival's effect has run, nothing has been asked. Nothing may be shown. */
    @Test
    fun `nothing is rendered before the arrival has asked`() {
        assertNull(answeredThread(current = thread("a"), request = null))
        assertNull(answeredThread(current = null, request = null))
    }

    /** The host is still holding what it held when we asked: the answer has not landed. */
    @Test
    fun `the thread the arrival asked against is not an answer`() {
        val stale = thread("a")
        assertNull(answeredThread(current = stale, request = ReaderRequest(against = stale)))
    }

    /** The first arrival of all: asked against null, and null is still what is there. */
    @Test
    fun `an empty host is not an answer either`() {
        assertNull(answeredThread(current = null, request = ReaderRequest(against = null)))
    }

    /** A new thread on the host is the answer — including an empty one, which means "none". */
    @Test
    fun `anything the host puts there afterwards is the answer`() {
        val stale = thread("a")
        val fresh = thread("b")
        assertSame(fresh, answeredThread(fresh, ReaderRequest(against = stale)))

        val nothingToRead = ReaderThread(title = null, cards = emptyList())
        assertSame(nothingToRead, answeredThread(nothingToRead, ReaderRequest(against = stale)))
    }

    /**
     * Identity, not equality — the case a `==` would get wrong.
     *
     * The rotation in `AppVaultHost.pickOne` can legitimately serve the same item twice in a row
     * (a vault holding one readable item always will), and `ReaderThread` is a data class, so the
     * second answer is *equal* to the first. It is still an answer: comparing by value would leave
     * the reader waiting forever on precisely the vault that has the least to show.
     */
    @Test
    fun `an equal but distinct thread is an answer`() {
        val first = thread("a")
        val servedAgain = thread("a")
        assertSame(servedAgain, answeredThread(servedAgain, ReaderRequest(against = first)))
    }
}
