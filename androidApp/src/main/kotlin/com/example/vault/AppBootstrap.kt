package com.example.vault

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.vault.android.auth.AuthConfig
import com.example.vault.android.auth.AuthController
import com.example.vault.android.auth.AuthState
import com.example.vault.android.auth.VaultIdentity
import com.example.vault.android.data.VaultDataGraph
import com.example.vault.android.data.remote.AccessTokenProvider
import com.example.vault.android.data.remote.SupabaseConfig
import com.example.vault.android.export.ExportController
import com.example.vault.android.work.VaultWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The two objects that outlive every screen, and the one place they are made.
 *
 * ## Why this is not in `Application.onCreate`
 *
 * `TECH.md` C1 makes the local database the read source of truth and the cold start sacred:
 * nothing may sit between the process starting and the first frame. Both of the things below
 * touch disk — [AuthController.restore] reads the session file, and the first use of
 * [VaultDataGraph.repository] opens the SQLCipher vault, which loads a native library and unseals
 * a Keystore key. So `VaultApp` stays an empty class and this runs *behind* the first frame, from
 * a coroutine, on [Dispatchers.IO].
 *
 * ## Why it is process-scoped rather than Activity-scoped
 *
 * [VaultDataGraph.install] already keeps one graph per process because the widget will read the
 * same encrypted file from the same trust boundary. The [AuthController] has to be the same one
 * that graph's [AccessTokenProvider] closes over, or a rotated refresh token would be written by
 * one instance and ignored by another.
 */
object AppBootstrap {

    @Volatile
    private var controller: AuthController? = null

    /** The one [AuthController] in this process. Cheap to construct; does no I/O until asked. */
    fun auth(context: Context): AuthController {
        controller?.let { return it }
        return synchronized(this) {
            controller ?: AuthController(context.applicationContext).also { controller = it }
        }
    }

    /**
     * Open the vault for [identity] and start the sync schedule.
     *
     * Idempotent, and deliberately the only call site of [VaultDataGraph.install] and
     * [VaultWork.schedulePeriodic] in the app. Both workers guard on `VaultDataGraph.peek()`, so
     * until this has run they return success and do nothing — which is correct while the owner
     * is unknown and wrong for one second longer than that.
     *
     * Blocking work — opening the database — happens on the caller's dispatcher; call it from IO.
     *
     * The graph is bound to the vault it was installed with for the life of the process. Changing
     * which vault this phone holds is [AuthController.forgetVaultOnThisDevice], which is a
     * deliberate, rare act; picking up the new one on the next launch is the right cost for not
     * having two SQLCipher connection pools open at once.
     */
    fun openVault(context: Context, identity: VaultIdentity): VaultDataGraph {
        val app = context.applicationContext
        val authConfig = AuthConfig.from(app)
        val graph = VaultDataGraph.install(
            VaultDataGraph(
                context = app,
                // The same two values the auth layer resolved: `BuildConfig.API_BASE_URL` per
                // build type, and the publishable anon key. There is no second source of truth
                // for where the server is.
                config = SupabaseConfig(baseUrl = authConfig.baseUrl, anonKey = authConfig.anonKey),
                vaultId = identity.vaultId,
                // Not the session token captured now: a token expires, and the provider is asked
                // again on every call so a refresh in the auth layer is picked up here.
                tokens = AccessTokenProvider { auth(app).accessToken() },
                // Which vault the *session* is for, asked fresh on every sync run rather than
                // captured here — a sign-in that happens later in this process changes the answer
                // without changing the vault this graph is bound to. `SyncDriver.ownsVault` says
                // at length what happens if a run pushes into the wrong one.
                sessionVaultId = { auth(app).authState.value.identity?.vaultId },
            ),
        )
        // Touch the lazies that open the database while we are still off the main thread.
        graph.repository
        // A vault with no `vault` row cannot be exported, and on a device that has never signed in
        // nothing else was ever going to write one — the sync pull is its only other author. See
        // `LocalVaultRow`. Idempotent, and it never overwrites a row that has been synced.
        graph.ensureVaultRow(identity.personId)
        VaultWork.schedulePeriodic(app)
        VaultWork.syncNow(app)
        return graph
    }

    /** The vault, if it has been opened. Null before sign-in and on a fresh install. */
    fun vaultOrNull(): VaultDataGraph? = VaultDataGraph.peek()

    /**
     * The export feature, wired to this process's one vault and its one [AuthController].
     *
     * `TECH.md` C3 calls always-available export a **feature**, and `STRATEGY.md` §4 promises it
     * *"any time, no account needed"* — so this is constructed here rather than at whatever screen
     * happens to offer it, for two reasons that are not style:
     *
     * · The [AuthController] must be the same instance the data graph's [AccessTokenProvider]
     *   closes over. `ExportController` takes one so it can prefer the server's more complete copy
     *   when a session exists; a second, separately-constructed controller would hold a stale
     *   refresh token and this class's whole reason for existing (see the KDoc above) would be
     *   quietly undone by the export screen.
     * · The database is handed over as a **provider**, not an instance, so the export screen can
     *   be composed on a device whose vault has not been opened yet — `ExportController` reads it
     *   on [Dispatchers.IO] at the moment the owner picks a destination, and reports
     *   `NothingToExport` rather than crashing when there is none.
     *
     * Offline is the default path and needs nothing from here: `LocalVaultExportSource` reads the
     * open SQLCipher database, and [VaultDataGraph.ensureVaultRow] — called by [openVault] above —
     * is what guarantees the `vault` row it opens with exists on a device that has never signed in.
     *
     * **This does not make export reachable.** Nothing in `AvDestination` offers it yet; a screen
     * has to be given a way in. This is the seam that screen builds against.
     */
    fun export(context: Context): ExportController {
        val app = context.applicationContext
        return ExportController(
            context = app,
            auth = auth(app),
            database = { vaultOrNull()?.database },
        )
    }
}

/**
 * Who is signed in, and the vault that follows from it, as composition state.
 *
 * **[AuthState.SignedOut] is not a wall.** `AuthController`'s KDoc is explicit: reading, adding,
 * exporting and the crisis resources all work signed out, and the cached [VaultIdentity] outlives
 * the session. So this class gates nothing on `SignedIn` — the only thing it asks is whether this
 * device knows *which vault it holds*, because with no [VaultIdentity] there is no vault to open
 * and nothing to read.
 */
@Stable
class AppSession internal constructor(
    context: Context,
    internal val auth: AuthController,
) {

    private val app = context.applicationContext

    var state: AuthState by mutableStateOf(AuthState.Loading)
        private set

    /** The data layer, once the owner is known. Null until then, and never a reason to crash. */
    var vault: VaultDataGraph? by mutableStateOf(null)
        private set

    /** The vault this device holds, whether or not there is a session for it right now. */
    val identity: VaultIdentity? get() = state.identity

    /** True only on a device that has never held a vault. Not "signed out" — see the class KDoc. */
    val neverHadAVault: Boolean get() = state !is AuthState.Loading && identity == null

    /** Read the session off disk, then open the vault behind it. Runs off the main thread. */
    suspend fun start() {
        adopt(withContext(Dispatchers.IO) { auth.restore() })
    }

    /**
     * The vault is opened at most once, by whichever [adopt] gets here first.
     *
     * The cheap `vault != null` check cannot carry that on its own: [adopt] suspends for the
     * length of a SQLCipher open — a native library load and a Keystore unseal — and there are
     * two callers, `MainActivity`'s `LaunchedEffect` and `AppSignIn`, either of which can arrive
     * while the other is inside that window.
     */
    private val opening = Mutex()

    /** Take a state the auth layer just produced — a sign-in, or a sign-out. */
    suspend fun adopt(next: AuthState) {
        state = next
        if (vault != null) return
        opening.withLock {
            // Re-checked under the lock, because two adopts can both pass the check above.
            // Opening twice is not merely wasteful: with no session both would call
            // `identityOrCreateLocal`, whose read-then-mint is not atomic, so the second would
            // persist a SECOND vault id over the first while `VaultDataGraph.install` — first
            // caller wins — keeps the graph bound to the first. Every read would then filter on
            // a `vault_id` no row carries and the vault would be permanently, silently empty,
            // with the rows still on disk. Exactly the shape of failure this pass is for.
            if (vault != null) return@withLock
            // NOT `next.identity ?: return`. A device with no session still has a vault — see
            // AuthState's own KDoc and AuthController.identityOrCreateLocal. Returning early
            // here is what left the UI wired to no-op actions, so a note could be written,
            // "kept", and silently lost.
            val identity = next.identity ?: auth.identityOrCreateLocal()
            vault = withContext(Dispatchers.IO) { AppBootstrap.openVault(app, identity) }
        }
    }
}

/** The session for this composition. One per process; the Activity only holds a reference. */
@Composable
fun rememberAppSession(): AppSession {
    val context = LocalContext.current
    return remember(context) { AppSession(context, AppBootstrap.auth(context)) }
}
