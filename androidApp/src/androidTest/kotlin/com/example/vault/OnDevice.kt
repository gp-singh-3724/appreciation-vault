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
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import com.example.vault.android.auth.SessionStore
import com.example.vault.android.auth.SignOutReason
import com.example.vault.android.data.crypto.VaultKeyStore
import com.example.vault.android.data.db.VaultDatabaseFactory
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
     * The Keystore *entries* are deliberately left alone. They are re-sealed over on the next
     * write, and destroying a key alias mid-suite is how you get `file is not a database` on a
     * database this method has already removed.
     *
     * Call it before the Activity is launched, never after — [com.example.vault.android.data
     * .VaultDataGraph] is first-caller-wins for the life of a process, so a wipe that lands after
     * an open leaves the graph pointing at a file that is no longer there.
     */
    fun wipeVault(context: Context = app) {
        val store = SessionStore(context)
        store.clearSession(SignOutReason.OWNER_REQUESTED)
        store.clearIdentity()
        // The sealed database passphrase. Cleared with the file, never without it: a fresh
        // passphrase against old ciphertext is a permanent `file is not a database`.
        context.getSharedPreferences(VaultKeyStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        // Takes the -wal and -shm siblings with it, which a File.delete() would not.
        context.deleteDatabase(VaultDatabaseFactory.DATABASE_NAME)
    }

    /**
     * Where one test method leaves a fact for the next one, which runs in a different process.
     *
     * A field on the test class cannot carry this: the Orchestrator restarts the process between
     * methods, which is the entire point of the restart test. So it goes through the filesystem,
     * in the app's own private directory, alongside the vault it is making a claim about.
     */
    fun handoffFile(context: Context = app): File = File(context.filesDir, "on-device-handoff.txt")
}

/**
 * What this text node actually laid out to.
 *
 * `hasVisualOverflow` is the honest answer to "did it clip": it is set by the text layout itself
 * when the laid-out text does not fit the constraints it was given, which is precisely the failure
 * `DESIGN.md` §11 names for a fixed-height card at 200%. Measuring bounds instead only finds the
 * cases where the overflow escapes the parent, and a clipped card does not — that is what
 * clipping *is*.
 */
fun SemanticsNode.textLayout(): TextLayoutResult? {
    val action = config.getOrNull(SemanticsActions.GetTextLayoutResult) ?: return null
    val results = mutableListOf<TextLayoutResult>()
    action.action?.invoke(results)
    return results.firstOrNull()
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
