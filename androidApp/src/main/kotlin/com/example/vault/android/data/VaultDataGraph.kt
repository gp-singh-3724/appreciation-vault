package com.example.vault.android.data

import android.content.Context
import com.example.vault.android.data.crypto.VaultKeyStore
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
import com.example.vault.android.data.sync.SyncDriver
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.Log
import com.example.vault.shared.platform.systemClock
import com.example.vault.shared.platform.systemLog
import com.example.vault.shared.platform.systemUuidGenerator
import com.example.vault.shared.sync.SyncEngine
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers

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
            // The vault row and the person set have no cursor stream, so the transport fetches them
            // on the first page of each run. This is what tells it a run has begun; without it
            // "first page" would mean "first page ever installed" and the owner's surfacing prefs
            // and timezone would be read exactly once in this device's lifetime.
            onRunStart = { syncApi.beginRun() },
            log = log,
        )
    }

    val prefetcher: MediaPrefetcher by lazy {
        MediaPrefetcher(
            db = database,
            blobs = MediaBlobStore(appContext),
            fetch = SignedUrlBlobFetcher(http, config, tokens),
            clock = clock,
            io = Dispatchers.IO,
            log = log,
        )
    }

    val vault: VaultId get() = vaultId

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
