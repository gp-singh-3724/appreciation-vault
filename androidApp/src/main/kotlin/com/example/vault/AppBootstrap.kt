package com.example.vault

import android.content.Context
import android.database.SQLException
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
import com.example.vault.android.auth.awaitsServerVault
import com.example.vault.android.data.VaultDataGraph
import com.example.vault.android.data.adopt.VaultAdoption
import com.example.vault.android.data.adopt.VaultMigration
import com.example.vault.android.data.crypto.VaultKeyUnavailableException
import com.example.vault.android.data.remote.AccessTokenProvider
import com.example.vault.android.data.remote.SupabaseConfig
import com.example.vault.android.export.ExportController
import com.example.vault.android.work.BackgroundVault
import com.example.vault.android.work.VaultWork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.example.vault.shared.platform.LogEvent
import com.example.vault.shared.platform.LogKey
import com.example.vault.shared.platform.info
import com.example.vault.shared.platform.logFields
import com.example.vault.shared.platform.systemLog
import com.example.vault.shared.platform.warn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.TimeZone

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
 *
 * ## Two doors into the vault, not one
 *
 * [openVault] is the foreground door: the Activity, an owner present, the sync schedule started.
 * [vaultForBackground] is the other one, and it exists because WorkManager starts this process
 * itself — after a reboot, on the six-hourly tick, when the radio comes back — with no Activity
 * and no composition. Both workers used to guard on `VaultDataGraph.peek()` and return success
 * when it was null, which in every process WorkManager started was *every time*: the offline
 * vault was only ever as fresh as the last foreground session, which is C1 defeated by a lifecycle
 * detail. Now a worker opens the vault from the persisted identity, the same way the Activity
 * would, and only declines when this device genuinely holds no vault yet.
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
     * Idempotent, and deliberately the only call site of [VaultWork.schedulePeriodic] in the app.
     *
     * Blocking work — opening the database — happens on the caller's dispatcher; call it from IO.
     * It is allowed to throw, and every throw means the same thing to the caller: the vault is
     * not open. `AppSession.adopt` is the one place that catches, because it is the one place that
     * can render the honest state.
     *
     * The graph is bound to the vault it was installed with for the life of the process. Changing
     * which vault this phone holds is [AuthController.forgetVaultOnThisDevice], which is a
     * deliberate, rare act; picking up the new one on the next launch is the right cost for not
     * having two SQLCipher connection pools open at once.
     */
    fun openVault(context: Context, identity: VaultIdentity): VaultDataGraph {
        val app = context.applicationContext
        val graph = installGraph(app, identity)
        VaultWork.schedulePeriodic(app)
        VaultWork.syncNow(app)
        return graph
    }

    /**
     * The vault for a process WorkManager started, or null when this device holds none.
     *
     * Restores the session first — not for the identity alone but because `accessToken()` reads
     * the controller's in-memory state, which in a fresh process is `Loading` until
     * [AuthController.restore] has run, and a sync with a null token is a sync that reports
     * `NotSignedIn` and pushes nothing. Never mints a local identity: a device that has not opened
     * the app has nothing to sync and nothing to prefetch.
     *
     * Throws when the open itself fails; the worker turns that into a retry.
     */
    suspend fun vaultForBackground(context: Context): VaultDataGraph? {
        val app = context.applicationContext
        return BackgroundVault.resolve(
            peek = ::vaultOrNull,
            restore = { auth(app).restore().identity },
            install = { identity -> withContext(Dispatchers.IO) { installGraph(app, identity) } },
        )
    }

    /**
     * Assemble the graph, install it, and open the database — the part both doors share.
     *
     * Only the *first* call installs; a later one with the same identity is handed the graph the
     * process already has, and never opens a second connection pool.
     */
    internal fun installGraph(app: Context, identity: VaultIdentity): VaultDataGraph {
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
                // Which identity the *session* holds, asked fresh on every sync run rather than
                // captured here — a sign-in that happens later in this process changes the answer
                // without changing the vault this graph is bound to. `SyncDriver.ownsVault` says
                // at length what happens if a run pushes into the wrong one, and
                // `SyncDriver.vaultIsServerIssued` what happens if it pushes into one the server
                // never issued.
                sessionIdentity = { auth(app).authState.value.identity },
            ),
        )
        // Touch the lazies that open the database while we are still off the main thread.
        graph.repository
        // A vault with no `vault` row cannot be exported, and on a device that has never signed in
        // nothing else was ever going to write one — the sync pull is its only other author. See
        // `LocalVaultRow`. Idempotent, and it never overwrites a row that has been synced.
        graph.ensureVaultRow(identity.personId)
        return graph
    }

    /** The vault, if it has been opened. Null before sign-in and on a fresh install. */
    fun vaultOrNull(): VaultDataGraph? = VaultDataGraph.peek()

    /**
     * Take on [to] as the vault this device holds, carrying across whatever [from] held.
     *
     * The third door, and the one `installGraph`'s KDoc used to say did not exist: *"the graph is
     * bound to the vault it was installed with for the life of the process"*. It still is — but
     * a sign-in or a claim can resolve a **different** vault than the device-local one already
     * open, and until this existed that left two ids disagreeing for the rest of the process: the
     * graph reading and writing the local vault, the session naming the server's, and
     * `SyncDriver.ownsVault` (rightly) refusing to push between them. The owner's notes were safe
     * on disk and unreachable by any server, forever.
     *
     * So: the rows move ([VaultMigration], one transaction), the graph is rebound over the same
     * connection ([VaultDataGraph.rebound] — no second SQLCipher pool), and a sync is asked for so
     * the moved outbox drains into the vault the server will actually keep. An **empty** local
     * vault is simply replaced; a non-empty one is migrated, never dropped.
     *
     * Throws if the migration does, in which case nothing has changed: the transaction rolled
     * back and the graph was not swapped. The caller keeps the old identity and says nothing to
     * the owner beyond "not right now" — the vault they can see is still whole.
     */
    suspend fun adoptIdentity(
        context: Context,
        from: VaultIdentity?,
        to: VaultIdentity,
    ): VaultDataGraph {
        val app = context.applicationContext
        val log = systemLog()
        val result = withContext(Dispatchers.IO) {
            VaultAdoption.perform(
                from = from,
                to = to,
                peek = ::vaultOrNull,
                vaultOf = { it.vault },
                open = { identity -> installGraph(app, identity) },
                migrate = { graph, source, target ->
                    try {
                        VaultMigration.adopt(
                            db = graph.database,
                            from = source,
                            to = target,
                            timezone = TimeZone.getDefault().id,
                        )
                    } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                        // The class name only; a SQLite message can carry a path (`TECH.md` §6).
                        log.warn(
                            LogEvent.VAULT_ADOPTION_FAILED,
                            logFields { put(LogKey.VAULT_ID, target.vaultId) },
                        )
                        throw failure
                    }
                },
                rebind = { graph, identity ->
                    val next = graph.rebound(identity.vaultId)
                    val installed = VaultDataGraph.replace(previous = graph, next = next)
                    installed.ensureVaultRow(identity.personId)
                    installed
                },
            )
        }
        when (result) {
            is VaultAdoption.Result.Adopted -> {
                log.info(
                    LogEvent.VAULT_ADOPTED,
                    logFields {
                        put(LogKey.VAULT_ID, to.vaultId)
                        when (val moved = result.outcome) {
                            VaultMigration.Outcome.Replaced -> put(LogKey.OUTCOME, Adoption.REPLACED)
                            is VaultMigration.Outcome.Migrated -> {
                                put(LogKey.OUTCOME, Adoption.MIGRATED)
                                put(LogKey.ROW_COUNT, moved.items)
                            }
                        }
                    },
                )
                // The moved outbox is owed to the server's vault now; and a claimed vault has
                // revealed messages waiting to be pulled into it.
                VaultWork.syncNow(app)
            }

            // `installGraph` already scheduled nothing; `openVault` is the door that does, and
            // a device that reached here through `Opened` has no Activity asking for a schedule.
            is VaultAdoption.Result.Opened -> VaultWork.syncNow(app)
            is VaultAdoption.Result.Unchanged -> Unit
        }
        return result.graph
    }

    /**
     * One sync run, now, in the caller's coroutine — the exception to "nothing waits for the
     * network", made once and on purpose.
     *
     * After a claim the vault the owner is about to land in is the server's, and the messages
     * written for them are on the server. `VaultWork.syncNow` would fetch them a few seconds
     * later, which is a few seconds of "There is nothing here yet" in front of somebody who was
     * just told there is. The sign-in screen is already waiting on the network; waiting one more
     * round trip there, with a bound, is cheaper than the empty state being the first thing they
     * see. Bounded, best-effort, and silent on failure: the scheduled sync follows regardless.
     */
    suspend fun pullNow(context: Context, timeoutMs: Long = FIRST_PULL_TIMEOUT_MS) {
        val graph = vaultOrNull() ?: return
        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                try {
                    graph.syncDriver.runOnce()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (@Suppress("TooGenericExceptionCaught") _: Throwable) {
                    // `runOnce` classifies its own failures; anything that escapes is a bug in
                    // the run, and the scheduled sync below is the retry.
                }
            }
        }
        VaultWork.syncNow(context.applicationContext)
    }

    private const val FIRST_PULL_TIMEOUT_MS = 20_000L

    /** For the log line: which of the two things [adoptIdentity] did. */
    private enum class Adoption { REPLACED, MIGRATED }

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
     * open SQLCipher database, and [VaultDataGraph.ensureVaultRow] — called by [installGraph]
     * above — is what guarantees the `vault` row it opens with exists on a device that has never
     * signed in.
     *
     * Reachable from exactly one place so far: the vault-unavailable state, where the owner is
     * offered a copy of whatever this device can still read.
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

// ── Opening the vault without taking the app down ────────────────────────────────────────────

/**
 * Why the vault did not open, in the four shapes a screen can say something useful about.
 *
 * Deliberately a classification and not the exception: the exception carries a file path or a
 * Keystore message, and `TECH.md` §6 keeps both out of anything that renders or logs.
 */
enum class VaultOpenFailure {
    /** The Keystore would not answer, and nothing proved the key is gone. Usually clears itself. */
    KEY_UNAVAILABLE,

    /** The file could not be read or written — a full disk, an ejected card, a damaged file. */
    STORAGE,

    /** `libsqlcipher.so` is not in this install: a split APK missing the device's ABI. */
    NATIVE_LIBRARY,

    UNKNOWN,
    ;

    companion object {
        fun of(failure: Throwable): VaultOpenFailure = when (failure) {
            is VaultKeyUnavailableException -> KEY_UNAVAILABLE
            is SQLException -> STORAGE
            is IOException -> STORAGE
            is UnsatisfiedLinkError -> NATIVE_LIBRARY
            else -> UNKNOWN
        }
    }
}

/** One attempt to open the vault: the graph, or the reason there is none. */
sealed interface VaultOpenAttempt<out T> {
    data class Opened<T>(val vault: T) : VaultOpenAttempt<T>
    data class Failed(val failure: VaultOpenFailure) : VaultOpenAttempt<Nothing>
}

/**
 * Run [open] and refuse to let it take the process with it.
 *
 * Every launch used to run the open inside a `LaunchedEffect` with no catch. A disk-full
 * `SQLiteFullException`, a damaged file, a device whose split APK lacks `libsqlcipher.so`, a
 * Keystore `ProviderException` — a `RuntimeException`, which nothing in the key path caught —
 * each one crashed the app on every launch, forever, with no route to the crisis resources and no
 * route to an export. A crash loop is the exact opposite of what this app is for.
 *
 * Only cancellation passes through: it means the caller is being torn down, and swallowing it
 * would report a torn-down composition as a broken vault.
 */
internal suspend fun <T> guardVaultOpen(open: suspend () -> T): VaultOpenAttempt<T> = try {
    VaultOpenAttempt.Opened(open())
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
    // The class name only. The message can carry a path or a Keystore detail; neither may reach
    // a log (`TECH.md` §6). `runCatching` because `android.util.Log` is a throwing stub on the JVM.
    val kind = VaultOpenFailure.of(failure)
    runCatching {
        android.util.Log.w("vault", "vault_open_failed kind=${kind.name.lowercase()}")
    }
    VaultOpenAttempt.Failed(kind)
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

    /**
     * Why the vault is not open, when an attempt to open it has failed. Null while nothing has
     * been tried, while it is opening, and once it is open.
     *
     * A state with a name rather than an exception in flight, because `MainActivity` renders it:
     * the vault-unavailable face still reaches the crisis resources and offers an export, and it
     * offers [retry] — most of the failures behind it clear themselves.
     */
    var vaultFailure: VaultOpenFailure? by mutableStateOf(null)
        private set

    /** The vault this device holds, whether or not there is a session for it right now. */
    val identity: VaultIdentity? get() = state.identity

    /** True only on a device that has never held a vault. Not "signed out" — see the class KDoc. */
    val neverHadAVault: Boolean get() = state !is AuthState.Loading && identity == null

    /**
     * Signed in, over a vault no server has issued. See [awaitsServerVault]: the state a refused
     * claim leaves behind, in which sync is off and nothing written here reaches the server until
     * the account is bound to a collection or given a vault of its own. `MainActivity` keeps the
     * claim step reachable while this is true.
     */
    val awaitingServerVault: Boolean get() = state.awaitsServerVault

    /** Read the session off disk, then open the vault behind it. Runs off the main thread. */
    suspend fun start() {
        // `restore` reads the session store, which unseals through the Keystore too. It gets the
        // same guard as the vault: a Keystore that will not answer must not crash the launch.
        when (val restored = guardVaultOpen { withContext(Dispatchers.IO) { auth.restore() } }) {
            is VaultOpenAttempt.Opened -> {
                adopt(restored.vault)
                // Signed in: ask, once, whether the server still says this is the vault. A claim
                // made on the web after this phone signed in, or a recovery that released the
                // empty account this phone provisioned, moves the account with no word to the
                // device. After the vault is open and behind the first frame — the answer, when
                // it differs, is applied through `adopt` below like any other state.
                if (restored.vault is AuthState.SignedIn) {
                    guardVaultOpen { auth.refreshIdentity() }
                }
            }

            is VaultOpenAttempt.Failed -> vaultFailure = restored.failure
        }
    }

    /**
     * Keep [state] and [vault] in step with the auth layer for as long as the composition lives.
     *
     * The auth controller changes its own state from places this class does not call — a refresh
     * that is rejected, an identity adopted after a claim — and until this existed the screens
     * only learned about them by way of the next explicit [adopt]. Collecting is what makes an
     * adopted vault land in front of the owner without a relaunch.
     */
    suspend fun follow() {
        coroutineScope {
            launch {
                auth.authState.collect { next ->
                    if (next !is AuthState.Loading) adopt(next)
                }
            }
            launch {
                // The graph itself, when it is swapped for one rebound to an adopted identity.
                // The auth state may not change at all at that moment — it was already naming
                // the new vault before the rows moved — so the graph is followed in its own right.
                VaultDataGraph.current.collect { graph ->
                    if (graph != null && vault != null && graph !== vault) vault = graph
                }
            }
        }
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

    /** Take a state the auth layer just produced — a sign-in, a sign-out, an adopted identity. */
    suspend fun adopt(next: AuthState) {
        state = next
        if (vault != null) {
            // The process's graph can have been swapped underneath this one: an identity the
            // server resolved differed from the vault this phone held, and `AppBootstrap.
            // adoptIdentity` rebound the graph over the same database. The composition keys its
            // host on this property, so picking the swap up here is what puts the adopted vault —
            // and everything migrated into it — in front of the owner.
            AppBootstrap.vaultOrNull()?.let { current -> if (current !== vault) vault = current }
            return
        }
        opening.withLock {
            // Re-checked under the lock, because two adopts can both pass the check above.
            // Opening twice is not merely wasteful: with no session both would call
            // `identityOrCreateLocal`, whose read-then-mint is not atomic, so the second would
            // persist a SECOND vault id over the first while `VaultDataGraph.install` — first
            // caller wins — keeps the graph bound to the first. Every read would then filter on
            // a `vault_id` no row carries and the vault would be permanently, silently empty,
            // with the rows still on disk. Exactly the shape of failure this pass is for.
            if (vault != null) return@withLock
            val attempt = guardVaultOpen {
                withContext(Dispatchers.IO) {
                    // NOT `next.identity ?: return`. A device with no session still has a vault
                    // — see AuthState's own KDoc and AuthController.identityOrCreateLocal.
                    // Returning early here is what left the UI wired to no-op actions, so a note
                    // could be written, "kept", and silently lost.
                    val identity = next.identity ?: auth.identityOrCreateLocal()
                    AppBootstrap.openVault(app, identity)
                }
            }
            when (attempt) {
                is VaultOpenAttempt.Opened -> {
                    vault = attempt.vault
                    vaultFailure = null
                }

                is VaultOpenAttempt.Failed -> vaultFailure = attempt.failure
            }
        }
    }

    /**
     * Try to open the vault again, from the vault-unavailable face.
     *
     * Back through [start] when the session itself never restored, back through [adopt] with
     * the state already in hand otherwise. Nothing on disk changed in between; what may have is
     * the Keystore daemon, the free space, or the moment.
     */
    suspend fun retry() {
        vaultFailure = null
        if (state is AuthState.Loading) start() else adopt(state)
    }
}

/** The session for this composition. One per process; the Activity only holds a reference. */
@Composable
fun rememberAppSession(): AppSession {
    val context = LocalContext.current
    return remember(context) { AppSession(context, AppBootstrap.auth(context)) }
}
