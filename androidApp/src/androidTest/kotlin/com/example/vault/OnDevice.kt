package com.example.vault

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
// `getOrNull` is a top-level extension on SemanticsConfiguration, not a member of it — the
// members are `getOrElse`/`getOrElseNullable`. Without this import every read below fails to
// resolve, which is exactly how this file did not compile.
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.MultiParagraph
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import com.example.vault.android.auth.SessionStore
import com.example.vault.android.auth.SignOutReason
import com.example.vault.android.data.crypto.VaultKeyStore
import com.example.vault.android.data.db.VaultDatabaseFactory
import com.example.vault.android.data.media.MediaBlobStore
import com.example.vault.android.work.VaultWork
import java.io.File

/**
 * The shared machinery of the on-device suite.
 *
 * ## Why this suite exists at all
 *
 * There were 135 green JVM tests and zero instrumentation tests when a note could be written,
 * "kept", and silently lost: the composer was wired to the default no-op [
 * com.example.vault.android.ui.model.VaultActions], and SQLCipher never opened a database at all
 * because the one path a device with no session takes returned early. Neither fact is observable
 * off a device. A JVM test can call `AppVaultHost.add` and see a row; it cannot see whether the
 * button on the screen is connected to that call, whether the file on disk is encrypted, or
 * whether anything survives the process dying.
 *
 * So every assertion in this package is about something a unit test structurally cannot reach:
 * composition-local wiring, a real SQLCipher file, a real process restart, and a real layout at a
 * real font scale.
 */
object OnDevice {

    /** The app under test — NOT the instrumentation context, which has its own data directory. */
    val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** The one encrypted file. Named through the factory so a rename cannot leave this stale. */
    fun databaseFile(context: Context = app): File =
        context.getDatabasePath(VaultDatabaseFactory.DATABASE_NAME)

    /**
     * The header every *unencrypted* SQLite file begins with.
     *
     * This is the whole test for "is it actually encrypted". SQLite writes this magic in the
     * clear at offset 0 of page 1; SQLCipher encrypts page 1 along with everything else, so an
     * encrypted database begins with random-looking ciphertext instead. It is the cheapest
     * possible check and it is the one that would have failed loudly when the vault was being
     * opened with a bare driver.
     */
    const val SQLITE_MAGIC_TEXT: String = "SQLite format 3"

    val SQLITE_MAGIC: ByteArray = SQLITE_MAGIC_TEXT.toByteArray(Charsets.US_ASCII)

    /** True when [file] is a plain, readable-by-anyone SQLite database. */
    fun looksUnencrypted(file: File): Boolean {
        if (file.length() < SQLITE_MAGIC.size) return false
        val head = ByteArray(SQLITE_MAGIC.size)
        file.inputStream().use { it.read(head) }
        return head.contentEquals(SQLITE_MAGIC)
    }

    /** The first bytes of [file], for a failure message that says what was actually there. */
    fun header(file: File, bytes: Int = 16): String {
        if (!file.exists()) return "<no file>"
        val head = ByteArray(bytes)
        val read = file.inputStream().use { it.read(head) }
        if (read <= 0) return "<empty>"
        return head.take(read).joinToString(" ") { "%02x".format(it) }
    }

    /**
     * Poll [condition] off the Compose clock.
     *
     * [ComposeTestRule.waitUntil] is the right tool for "a node appeared"; this one is for facts
     * about the *filesystem*, which no amount of composition idleness will bring about — the
     * SQLCipher open happens on `Dispatchers.IO` behind the first frame, on purpose (`TECH.md`
     * C1), so the test has to wait for the disk rather than for the UI.
     */
    fun awaitTrue(timeoutMs: Long = 30_000, describe: () -> String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        throw AssertionError("Timed out after ${timeoutMs}ms waiting for: ${describe()}")
    }

    private const val POLL_MS = 100L

    /**
     * A device that has never held a vault, made out of one that has.
     *
     * This is the state the whole first assertion is about — no session, no identity, no database
     * — and it cannot be arranged by `clearPackageData`, which the Orchestrator would apply
     * between *every* method and so would destroy the note the restart test writes. So it is done
     * by hand, through the app's own storage APIs rather than by deleting files: SharedPreferences
     * caches its map per process, and a file removed underneath a loaded instance is still there
     * as far as the code under test is concerned.
     *
     * ## Everything that outlives a process, not only the three things that used to be listed
     *
     * The Orchestrator gives every `@Test` a new process, so no field and no static can carry
     * state between methods. What *can* is the app's private directory — and until this method
     * covered all of it, three kinds of residue reached the next test:
     *
     *  - **Preferences other than the two named here.** `PrefsRevealLedger` ("vault.reveal")
     *    remembers which collections have already had their ceremony, `CrisisPreferences` a
     *    region override, `RevealSound` a sound preference. All three are read by screens the
     *    end-to-end tests drive, all three survive a deleted database, and none of them was
     *    being cleared. So the whole `shared_prefs` directory is enumerated rather than a list of
     *    names kept in step with the app by hand — a new preferences file joining the app must
     *    not silently rejoin the next test.
     *  - **Queued work.** `VaultWork` enqueues its sync and prefetch through WorkManager, which
     *    keeps its queue in a database of its own beside the vault's. An enqueued job is not a
     *    value: it is *code*, and it runs in whichever process WorkManager next initialises in —
     *    which, with one process per method, is the next test's.
     *    A sync started by an earlier method opening a repository against the vault the current
     *    method is about to write into is the sharpest form of cross-test interference there is.
     *  - **Media blobs.** Named by media id in `noBackupFilesDir`, and unreferenced by anything
     *    once the metadata is gone. `MediaBlobStore.deleteAll` is what the app itself calls when
     *    the encrypted database is discarded; this is the same discard.
     *
     * ## What is deliberately left alone
     *
     * The Keystore *entries*. They are re-sealed over on the next write, and destroying a key
     * alias mid-suite is how you get `file is not a database` on a database this method has
     * already removed.
     *
     * And [handoffFile] — it lives in `filesDir`, which nothing here touches. It must survive:
     * a two-phase test wipes the device in its first method and then reads its own claim back in
     * the second, so a wipe that took the handoff with it would make the restart test unable to
     * say anything at all.
     *
     * Call it before the Activity is launched, never after — [com.example.vault.android.data
     * .VaultDataGraph] is first-caller-wins for the life of a process, so a wipe that lands after
     * an open leaves the graph pointing at a file that is no longer there.
     */
    fun wipeVault(context: Context = app) {
        // First, so nothing re-enters the state being torn down halfway through it.
        VaultWork.cancelAll(context)

        val store = SessionStore(context)
        store.clearSession(SignOutReason.OWNER_REQUESTED)
        store.clearIdentity()
        // The sealed database passphrase. Cleared with the file, never without it: a fresh
        // passphrase against old ciphertext is a permanent `file is not a database`. Named
        // explicitly as well as swept below, because that pairing is the rule and a reader of
        // this method has to be able to see it.
        clearPreferences(context, VaultKeyStore.PREFS_NAME)
        preferenceFileNames(context).forEach { clearPreferences(context, it) }

        MediaBlobStore.deleteAll(context)

        // Takes the -wal and -shm siblings with it, which a File.delete() would not.
        context.deleteDatabase(VaultDatabaseFactory.DATABASE_NAME)
    }

    /**
     * Every preferences file this app has ever written on this device.
     *
     * Read off the directory rather than from a list of constants: the failure being prevented is
     * a *new* preference joining the app and quietly joining the next test with it, and a
     * hand-kept list is exactly what does not notice that.
     *
     * Libraries' own stores are skipped by prefix. WorkManager keeps bookkeeping of its own in
     * here, and the way to put its queue down is [VaultWork.cancelAll] — speaking to the manager
     * rather than reaching into its storage behind it. "Wipe the app's state" does not mean
     * stamping on a dependency's internals.
     */
    private fun preferenceFileNames(context: Context): List<String> {
        val directory = File(context.applicationInfo.dataDir, PREFS_DIRECTORY)
        val files = directory.listFiles().orEmpty()
        return files
            .mapNotNull { file -> file.name.removeSuffix(PREFS_SUFFIX).takeIf { it != file.name } }
            .filterNot { name -> NOT_THIS_APPS.any { name.startsWith(it) } }
    }

    /** `commit`, not `apply`: the next line of a test reads this back. */
    private fun clearPreferences(context: Context, name: String) {
        context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private const val PREFS_DIRECTORY = "shared_prefs"

    private const val PREFS_SUFFIX = ".xml"

    /** Prefixes owned by libraries rather than by this app. */
    private val NOT_THIS_APPS = listOf("androidx.", "com.google.")

    /**
     * Where one test method leaves a fact for the next one, which runs in a different process.
     *
     * A field on the test class cannot carry this: the Orchestrator restarts the process between
     * methods, which is the entire point of the restart test. So it goes through the filesystem,
     * in the app's own private directory, alongside the vault it is making a claim about.
     */
    fun handoffFile(context: Context = app): File = File(context.filesDir, "on-device-handoff.txt")

    /**
     * A handoff belonging to one test class.
     *
     * There is more than one two-phase test now — a note surviving a restart, and a vault that
     * opens with nothing to sync from — and both wipe the device in their first method. Sharing
     * one file would mean whichever ran second silently overwrote the other's claim, and the
     * failure would read as "the note was lost" rather than as "two tests collided".
     */
    fun handoffFile(name: String, context: Context = app): File =
        File(context.filesDir, "on-device-handoff-$name.txt")
}

/**
 * What this text node actually laid out to.
 */
fun SemanticsNode.textLayout(): TextLayoutResult? {
    val action = config.getOrNull(SemanticsActions.GetTextLayoutResult) ?: return null
    val results = mutableListOf<TextLayoutResult>()
    action.action?.invoke(results)
    return results.firstOrNull()
}

/**
 * What this laid-out text lost, or `null` when all of it survives to the screen.
 *
 * ## Not `hasVisualOverflow`
 *
 * The obvious answer is [TextLayoutResult.hasVisualOverflow], and it is the wrong one. It is
 * `didOverflowWidth || didOverflowHeight`, and the width half compares
 * `multiParagraph.width` against `size.width` — but those two are not the pair the name implies:
 *
 * - `multiParagraph.width` is the width the paragraph was laid out **into**: the incoming
 *   `constraints.maxWidth`, i.e. the column the text was offered.
 * - `size` is the node's **measured** size, which shrink-wraps to the ink.
 *
 * So `didOverflowWidth` is true of every string narrower than its column — which is nearly every
 * label in a design that does not stretch its type — and false of nothing that matters. Measured
 * on this app at 200% on API 36 (`density 2.625`, 126 text nodes across every built surface, both
 * palettes): `multiParagraph.width == constraints.maxWidth` in 126 cases out of 126, and
 * `didOverflowWidth` was set in exactly the 61 cases where `size.width < multiParagraph.width` —
 * the two-word eyebrow "YOUR VAULT" reported as overflowing at `size=449x82` inside a
 * `maxWidth=944` column, with the screenshot showing it sitting in the middle of a mostly empty
 * line. It reports "this text is *narrower* than its column", which is the opposite of clipping.
 *
 * It is also, on its own, blind: the one thing that genuinely does get cut off horizontally is a
 * run too wide to break — and *that* case constrains `size.width` down to `maxWidth`, making
 * `multiParagraph.width > size.width` false. The flag fires for the healthy case and stays quiet
 * for the broken one.
 *
 * ## What is asked instead
 *
 * Three questions, each about a line that was laid out against the box it will be drawn in:
 *
 * 1. **Truncated.** [MultiParagraph.didExceedMaxLines] — a `maxLines` cap threw lines away.
 * 2. **Cut off at the bottom.** The paragraph is taller than the height the node was constrained
 *    to. This is `DESIGN.md` §11's headline failure: a fixed-height card with scaled text.
 * 3. **Cut off at the side.** A *glyph* was drawn outside the width the text was laid out into —
 *    a run with no break in it, in a column too narrow to hold it.
 *
 * The third one is the one with traps in it, and both of them are worth naming because both
 * produce a confident, wrong failure.
 *
 * **Ink, not advance width.** [MultiParagraph.getLineWidth] is `Layout.getLineMax`, which
 * includes the **trailing space a line was broken at**; Android lets that space hang past the
 * layout width, and the node measures without it. Every wrapped paragraph in this app therefore
 * has a line a few invisible pixels wider than its column — "Six people have written for you."
 * measures an 811px line in a 796px box, while the screenshot shows the sentence whole and
 * centred with room to spare. A tolerance wide enough to swallow a space at 200% is wide enough
 * to swallow a clipped character, so instead: `getLineEnd(line, visibleEnd = true)` is the last
 * character on the line that is not trailing whitespace, and [TextLayoutResult.getBoundingBox]
 * says where it was drawn. (Last character, so LTR — this app's two scripts, Latin and
 * Devanagari, are both LTR.)
 *
 * **Against the paragraph, not against `size`.** Those two are different spaces. `size` shrink-
 * wraps to the ink; the paragraph is laid out into the full `constraints.maxWidth`, and
 * [androidx.compose.ui.text.style.TextAlign] centres inside *that*. So a centred label reports
 * glyphs out at 532px in a "297px-wide box" purely because its column was 766px, which is not a
 * clip and does not render as one. `multiParagraph.width` is the width the text was actually
 * offered — measured on this app, it equals `constraints.maxWidth` in 126 cases out of 126 — so
 * it is the edge a glyph has to stay inside of.
 *
 * `TwoHundredPercentTextDoesNotClipTest.aDeliberatelyBrokenLayoutIsStillCaught` holds this
 * function to all three arms, so it cannot quietly decay into a function that returns `null`.
 */
fun TextLayoutResult.clipping(tolerancePx: Float = 1f): String? {
    val paragraph = multiParagraph

    if (paragraph.didExceedMaxLines) {
        return "truncated to ${layoutInput.maxLines} line(s) out of $lineCount"
    }

    if (paragraph.height > size.height + tolerancePx) {
        return "%.0fpx of text in a %dpx-tall box".format(paragraph.height, size.height)
    }

    val inkRight = (0 until lineCount).maxOfOrNull { line ->
        val lastVisible = getLineEnd(line, visibleEnd = true) - 1
        if (lastVisible < getLineStart(line)) 0f else getBoundingBox(lastVisible).right
    } ?: 0f
    if (inkRight > paragraph.width + tolerancePx) {
        return "a glyph drawn out to %.0fpx of a %.0fpx-wide column"
            .format(inkRight, paragraph.width)
    }

    return null
}

/**
 * Wait for a node to exist, on the wall clock rather than on the composition's.
 *
 * `ComposeTestRule.waitUntil` is the right tool when the rule launched the Activity. This suite's
 * two end-to-end tests launch it themselves — see the rule comment in
 * [ColdStartOpensAnEncryptedVaultTest] — so the composition being waited on arrives *after* the
 * rule, and the first fetch against it can land before any hierarchy exists at all. That is an
 * `IllegalStateException`, not an empty result, so it is caught and treated as "not yet".
 */
fun ComposeTestRule.awaitNode(
    matcher: SemanticsMatcher,
    describe: String,
    timeoutMs: Long = 30_000,
) {
    OnDevice.awaitTrue(timeoutMs = timeoutMs, describe = { describe }) {
        runCatching { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }
}

/** Matches everything, so the whole semantics tree can be walked. */
val anySemanticsNode = SemanticsMatcher("any semantics node") { true }

/** Every semantics node currently composed, merged nodes and their descendants alike. */
fun ComposeTestRule.everyNode(): List<SemanticsNode> =
    onAllNodes(anySemanticsNode, useUnmergedTree = true).fetchSemanticsNodes()

/**
 * Every string this node puts in front of a person — on screen or through TalkBack.
 *
 * All four properties, because `DESIGN.md` §13 is not a rule about pixels. A count announced to a
 * screen-reader user is the same count.
 */
fun SemanticsNode.spokenAndPrinted(): List<String> = buildList {
    config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
    config.getOrNull(SemanticsProperties.EditableText)?.let { add(it.text) }
    config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { add(it) }
    config.getOrNull(SemanticsProperties.StateDescription)?.let { add(it) }
}

/** This node and everything under it, depth first. */
fun SemanticsNode.selfAndDescendants(): List<SemanticsNode> =
    listOf(this) + children.flatMap { it.selfAndDescendants() }

/** The nodes under this one that actually draw words. */
fun SemanticsNode.textNodes(): List<SemanticsNode> = selfAndDescendants().filter {
    it.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true
}

/** Readable bounds, for an assertion message that says where a thing actually was. */
fun Rect.describe(): String =
    "l=%.1f t=%.1f r=%.1f b=%.1f".format(left, top, right, bottom)
