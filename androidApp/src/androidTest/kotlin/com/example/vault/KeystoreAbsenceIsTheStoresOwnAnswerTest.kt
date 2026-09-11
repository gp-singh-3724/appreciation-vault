package com.example.vault

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.data.crypto.AndroidKeystoreWrappingKeys
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On the real Keystore, "absent" comes from `getKey`, and `getKey` finds what was generated.
 *
 * ## Why this has to run on a device
 *
 * `VaultKeyStore` treats a `null` from [AndroidKeystoreWrappingKeys.existing] as *proof* that the
 * wrapping key is gone, and acts on it: the database is renamed out of the way and a fresh key is
 * generated over the alias. The JVM suite proves the decision logic; it cannot prove the one
 * platform fact the whole decision rests on, which is that the call `existing()` makes really
 * does return null for an alias that was never created, and a key for one that was. The first
 * version of this class derived absence from `KeyStore.aliases()` / `containsAlias()`, which on
 * Android answer "absent" for any error the daemon has — a fact no JVM fake would ever reproduce,
 * because a fake honours whatever contract its author believed in.
 *
 * So this exercises the real `AndroidKeyStore` provider end to end: absent → generated → found by
 * `existing()` → the found key opens what the generated one sealed → deleted → absent again. If
 * the provider ever threw for a never-created alias instead of answering null, every first run
 * would fail as "try again" forever; if it ever failed to find a generated entry, every launch
 * would set the vault aside. Both are the kind of thing only the device can say.
 *
 * ## Its own alias
 *
 * The vault's real alias is left strictly alone. Every test in this package shares the app's
 * data directory and its Keystore; deleting the vault's wrapping key mid-run is how a later test
 * meets `file is not a database` on a database it never touched.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreAbsenceIsTheStoresOwnAnswerTest {

    private val alias = "com.example.vault.test.wrapping-key." + System.nanoTime()
    private val keys = AndroidKeystoreWrappingKeys(alias)

    @After
    fun leaveNoEntryBehind() {
        runCatching { keys.delete() }
    }

    @Test
    fun aNeverCreatedAliasIsAbsentAndAGeneratedOneIsFound() {
        assertNull("a never-created alias must read as positively absent, not throw", keys.existing())

        val generated = keys.generate()
        val found = keys.existing()
        assertNotNull("the entry just generated must be found by the same call", found)

        // The found key is the generated key: what one sealed, the other opens.
        val passphrase = ByteArray(32) { (it * 5).toByte() }
        val sealed = keys.seal(passphrase, generated)
        assertArrayEquals(passphrase, keys.open(found!!, sealed))

        keys.delete()
        assertNull("after a delete the store itself says the alias is gone", keys.existing())
    }
}
