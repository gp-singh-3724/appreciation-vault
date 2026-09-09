package com.example.vault.android.data

import android.content.Context
import com.example.vault.android.data.crypto.VaultKeyStore
import com.example.vault.android.data.db.LocalVaultRow
import com.example.vault.android.data.db.SqlDelightLocalStore
import com.example.vault.android.data.db.VaultDatabaseFactory
import com.example.vault.android.data.media.MediaBlobStore
import com.example.vault.android.data.media.MediaPrefetcher
import com.example.vault.android.data.media.SignedUrlBlobFetcher
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.remote.AccessTokenProvider
import com.example.vault.android.data.remote.SupabaseConfig
import com.example.vault.android.data.remote.SupabaseHttp
import com.example.vault.android.data.remote.SupabaseSyncApi
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.media.OwnerPhotos
import com.example.vault.android.data.sync.SyncDriver
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.Log
import com.example.vault.shared.platform.systemClock
import com.example.vault.shared.platform.systemLog
import com.example.vault.shared.platform.systemUuidGenerator
import com.example.vault.shared.sync.SyncEngine
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import java.util.TimeZone

/**
 * The data layer, assembled by hand.
 *
 * No DI framework. `TECH.md` C4 is a solo developer and the object graph here is a dozen nodes with
 * one lifetime; annotation processing would add a build step, a generated-code failure mode and a
 * dependency to keep current, in exchange for saving this file.
 *
 * Everything is lazy so that opening the encrypted database — which loads a native library and
 * touches the Keystore — happens on first use rather than in `Application.onCreate`, where it would
 * be on the critical path of every cold start including the widget's.
 */
class VaultDataGraph(
    context: Context,
    private val config: SupabaseConfig,
    /**
     * The signed-in owner's vault. Supplied by the auth layer; the data layer has no opinion about
     * how it was obtained, only that reads and writes are scoped by it.
     */
    private val vaultId: VaultId,
    private val tokens: AccessTokenProvider,
    /**
     * The vault the **current session** owns, or null when there is no session or the auth layer
     * does not know yet.
     *
     * Read on every sync run rather than captured, because it changes under a live process: a
     * device that opened a device-local vault offline (`AuthController.identityOrCreateLocal`) and
     * then signed in is holding one vault id here and a different one there. See [syncDriver].
     */
    private val sessionVaultId: suspend () -> VaultId? = { null },
    private val clock: Clock = systemClock(),
    private val log: Log = systemLog(),
) {

    private val appContext = context.applicationContext

    private val keys: VaultKeyStore by lazy { VaultKeyStore(appContext) }

    val database: VaultDatabase by lazy {
        VaultDatabaseFactory.database(VaultDatabaseFactory.driver(appContext, keys))
    }

    private val http: HttpClient by lazy { SupabaseHttp.client() }

    val outbox: OutboxStore by lazy { OutboxStore(database) }

    val repository: VaultRepository by lazy {
        VaultRepository(
            db = database,
            vaultId = vaultId,
            outbox = outbox,
            clock = clock,
            uuids = systemUuidGenerator(),
            io = Dispatchers.IO,
        )
    }

    private val localStore: SqlDelightLocalStore by lazy {
        SqlDelightLocalStore(database, vaultId)
    }

    private val syncApi: SupabaseSyncApi by lazy { SupabaseSyncApi(http, config, tokens) }

    val syncDriver: SyncDriver by lazy {
        SyncDriver(
            engine = SyncEngine(api = syncApi, store = localStore, log = log),
            outbox = outbox,
            vaultId = vaultId,
            clock = clock,
            hasSession = { tokens.accessToken() != null },
            // A session that owns a *different* vault means this graph is holding a device-local
            // vault the server has never issued. See `SyncDriver.ownsVault` for what would happen
            // if it were pushed anyway; a session whose vault is unknown is not evidence of
            // anything and does not stop a run.
            ownsVault = { sessionVaultId()?.let { it == vaultId } ?: true },
            // The vault row and the person set have no cursor stream, so the transport fetches them
            // on the first page of each run. This is what tells it a run has begun; without it
            // "first page" would mean "first page ever installed" and the owner's surfacing prefs
            // and timezone would be read exactly once in this device's lifetime.
            onRunStart = { syncApi.beginRun() },
            log = log,
        )
    }

    /**
     * One blob store, shared by both directions.
     *
     * [MediaPrefetcher] writes blobs arriving from R2 and [OwnerPhotos] writes blobs the owner
     * picked. They are the same files in the same directory under the same naming rule, and two
     * instances would be two objects with a private opinion about where a photo lives — including
     * about `staging/`, which one of them clears wholesale at start-up.
     */
    private val blobs: MediaBlobStore by lazy { MediaBlobStore(appContext) }

    /**
     * The owner's own photos, from the picker to the vault.
     *
     * Here rather than constructed at the composer, because it holds the blob store above and
     * because a photo staged by a composer that was killed has to be swept by something with the
     * process's lifetime, not the sheet's.
     */
    val ownerPhotos: OwnerPhotos by lazy {
        OwnerPhotos(
            context = appContext,
            db = database,
            clock = clock,
            io = Dispatchers.IO,
            blobs = blobs,
        )
    }

    val prefetcher: MediaPrefetcher by lazy {
        MediaPrefetcher(
            db = database,
            blobs = blobs,
            fetch = SignedUrlBlobFetcher(http, config, tokens),
            clock = clock,
            io = Dispatchers.IO,
            log = log,
        )
    }

    val vault: VaultId get() = vaultId

    /**
     * Give this vault a `vault` row if the server has not.
     *
     * Called once, from `AppBootstrap.openVault`, off the main thread. See [LocalVaultRow] for why
     * a vault with no row is a vault that cannot be exported — which on a device that has never
     * signed in is every vault there is.
     */
    fun ensureVaultRow(ownerPersonId: PersonId) {
        LocalVaultRow.ensure(
            db = database,
            vaultId = vaultId,
            ownerPersonId = ownerPersonId,
            // The owner's own zone, which on a device with no server row is this device's. The
            // first pull replaces it with whatever the vault row actually says.
            timezone = TimeZone.getDefault().id,
        )
    }

    companion object {
        @Volatile
        private var instance: VaultDataGraph? = null

        /**
         * One graph per process, including the widget's.
         *
         * The widget reads the same encrypted file from the same trust boundary
         * (`TECH.md` §6.3); a second graph would mean a second SQLCipher connection pool and a
         * second Keystore unseal for no gain.
         */
        fun install(graph: VaultDataGraph): VaultDataGraph = synchronized(this) {
            instance ?: graph.also { instance = it }
        }

        /** Null before the owner is known — before sign-in, or in a process that has not set up. */
        fun peek(): VaultDataGraph? = instance
    }
}
