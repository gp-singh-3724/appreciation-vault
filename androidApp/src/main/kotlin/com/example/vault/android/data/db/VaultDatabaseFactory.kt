package com.example.vault.android.data.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.vault.android.data.crypto.VaultKeyStore
import com.example.vault.shared.db.VaultDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * The local vault, opened.
 *
 * ### Why SQLCipher and not the platform driver
 *
 * Two independent requirements land on the same answer, and the second one is the trap
 * (`TECH.md` §6.3, and the long comment in `shared/build.gradle.kts`):
 *
 * 1. **Encryption.** The on-device SQLite file is the read source of truth and therefore the copy
 *    an attacker actually reaches — a lost phone, a rooted phone, an ADB backup, a border.
 *    Server-side envelope encryption does nothing for it.
 * 2. **UPSERT.** The local schema uses `INSERT … ON CONFLICT … DO UPDATE` in fourteen places
 *    across the sync apply path. That syntax needs SQLite **3.24**. Android's *platform* SQLite is
 *    3.18 at API 26, 3.19 at 27, 3.22 at 28, and only reaches 3.28 at API 29. On `minSdk 26` a
 *    bare [AndroidSqliteDriver] over the platform helper would therefore throw a syntax error at
 *    runtime across the whole sync write path on Android 8.0, 8.1 and 9 — a device-only failure
 *    that no build and no test on a developer machine can catch.
 *
 * SQLCipher compiles its own SQLite into the APK, so the platform version stops mattering.
 * **Replacing this factory with the bare driver silently breaks Android 8 and 9.** If SQLCipher
 * ever goes, `minSdk` rises to 29 or all fourteen statements get rewritten.
 */
object VaultDatabaseFactory {

    const val DATABASE_NAME: String = "vault.db"

    /**
     * What an unreadable database is renamed to: `vault.db.unreadable-<epoch millis>`, with its
     * `-wal` / `-shm` / `-journal` siblings renamed alongside it under the same stem.
     */
    const val UNREADABLE_INFIX: String = ".unreadable-"

    /**
     * `sqlcipher-android` ships `libsqlcipher.so` but does not load it for you — 4.x has no
     * `loadLibs` and no static initialiser that calls `System.loadLibrary`. Loading it here once
     * means every entry point (the app process, the widget, a worker) goes through one place.
     */
    @Volatile
    private var nativeLoaded = false

    @Synchronized
    private fun loadNativeLibrary() {
        if (nativeLoaded) return
        System.loadLibrary("sqlcipher")
        nativeLoaded = true
    }

    /**
     * A driver over the encrypted file.
     *
     * The passphrase array is handed straight to SQLCipher and zeroed here afterwards, so the raw
     * key material has the shortest life this API allows. `clearPassphrase = false` stops SQLCipher
     * wiping the array before the helper has finished with it; the wipe below is ours.
     *
     * Everything in here is allowed to throw — a missing ABI split (`UnsatisfiedLinkError`), a
     * Keystore that would not answer (`VaultKeyUnavailableException`), a full disk or a damaged
     * file on open. None of it is caught at this level on purpose: the caller (`AppSession.adopt`)
     * is the one place that can render the honest answer, which is "the vault would not open just
     * now", with the crisis resources still one tap away. What this method guarantees is narrower
     * and absolute: **nothing on disk is deleted.**
     */
    fun driver(context: Context, keys: VaultKeyStore): SqlDriver {
        loadNativeLibrary()
        val app = context.applicationContext
        val key = keys.unseal()

        // The lost-Keystore recovery, completed.
        //
        // A fresh passphrase against the OLD ciphertext is not a recovery, it is a permanent crash:
        // SQLCipher throws `file is not a database` on open, every launch, with nothing anywhere that
        // would ever clear the file. So when the seal is PROVABLY unopenable — `VaultKeyStore` is
        // strict about what counts as proof — the unreadable database is set aside.
        //
        // Set aside, never deleted. This used to be `deleteDatabase` plus every media blob, and the
        // proof it acted on was "any exception at all". A vault on a device that never signed in
        // exists nowhere else; a rename costs some disk and can be undone by a person with adb, a
        // delete is the one failure this product cannot have. The blobs stay too: they are named by
        // media id and re-fetchable, and an orphaned photo on disk is a cheaper mistake than a
        // missing one.
        //
        // What comes back is a device with no sync state, which is exactly what `SyncSession.start`
        // treats as a full resync from the beginning of the stream.
        if (key.discardExistingDatabase) {
            setAside(app)
        }

        val passphrase = key.passphrase
        return try {
            AndroidSqliteDriver(
                schema = VaultDatabase.Schema,
                context = context.applicationContext,
                name = DATABASE_NAME,
                factory = SupportOpenHelperFactory(passphrase, null, false),
                // Subclassed, never replaced: the base class is what actually runs the SQLDelight
                // CREATE TABLEs and migrations. A hand-rolled Callback here would open an empty
                // database and every read would return nothing.
                callback = PragmaCallback(),
            )
        } finally {
            passphrase.fill(0)
        }
    }

    fun database(driver: SqlDriver): VaultDatabase = VaultDatabase(driver)

    /**
     * Rename the database and its journal siblings under a timestamped stem.
     *
     * Every sibling is moved, not only the main file: a `-wal` left behind would be replayed into
     * the fresh database SQLCipher creates next, under a key it was never written with.
     *
     * @return the stem the files were moved to, or null when there was nothing to move.
     */
    internal fun setAside(context: Context, now: Long = System.currentTimeMillis()): File? {
        val live = context.applicationContext.getDatabasePath(DATABASE_NAME)
        val stem = File(live.parentFile, live.name + UNREADABLE_INFIX + now)
        var moved = false
        for (suffix in SIBLINGS) {
            val from = File(live.path + suffix)
            if (!from.exists()) continue
            if (from.renameTo(File(stem.path + suffix))) moved = true
        }
        return stem.takeIf { moved }
    }

    private val SIBLINGS = listOf("", "-journal", "-wal", "-shm")

    /**
     * Per-connection pragmas. These are connection state, not file state, so they belong in a
     * callback rather than in a one-off statement after open.
     *
     * WAL is deliberate rather than inherited: the widget process and a WorkManager sync run touch
     * the same file at the same time, and in rollback-journal mode the widget's read blocks behind
     * the sync's write. That is a spinner on the 3am surface, which `TECH.md` C1 calls total
     * product failure.
     *
     * `onConfigure` runs after SQLCipher has keyed the connection and before any transaction, which
     * is the only point where both pragmas are legal.
     */
    private class PragmaCallback :
        AndroidSqliteDriver.Callback(VaultDatabase.Schema) {

        override fun onConfigure(db: SupportSQLiteDatabase) {
            super.onConfigure(db)
            // `PRAGMA journal_mode` RETURNS A ROW (the mode it settled on). SQLCipher routes
            // execSQL through executeForChangedRowCount, which throws on any statement that
            // produces a result set: "Queries can be performed using SQLiteDatabase query or
            // rawQuery methods only." That threw on every cold start and killed the process
            // before the first frame. It must go through query().
            db.query("PRAGMA journal_mode = WAL").use { it.moveToFirst() }
            db.execSQL("PRAGMA foreign_keys = ON")
        }
    }
}
