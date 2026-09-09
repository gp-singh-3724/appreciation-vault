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
import com.example.vault.android.work.VaultWork
import kotlinx.coroutines.Dispatchers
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
            ),
        )
        // Touch the lazies that open the database while we are still off the main thread.
        graph.repository
        VaultWork.schedulePeriodic(app)
        VaultWork.syncNow(app)
        return graph
    }

    /** The vault, if it has been opened. Null before sign-in and on a fresh install. */
    fun vaultOrNull(): VaultDataGraph? = VaultDataGraph.peek()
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

    /** Take a state the auth layer just produced — a sign-in, or a sign-out. */
    suspend fun adopt(next: AuthState) {
        state = next
        val identity = next.identity ?: return
        if (vault != null) return
        vault = withContext(Dispatchers.IO) { AppBootstrap.openVault(app, identity) }
    }
}

/** The session for this composition. One per process; the Activity only holds a reference. */
@Composable
fun rememberAppSession(): AppSession {
    val context = LocalContext.current
    return remember(context) { AppSession(context, AppBootstrap.auth(context)) }
}
