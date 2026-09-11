package com.example.vault

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import com.example.vault.android.design.AvTheme
import com.example.vault.android.design.toColor
import com.example.vault.android.ui.LocalVaultActions
import com.example.vault.android.ui.LocalVaultContent
import com.example.vault.android.ui.unavailable.VaultUnavailableFlow
import com.example.vault.android.work.VaultWork
import com.example.vault.shared.design.generated.AvColours

/**
 * The only Activity.
 *
 * A single-Activity app with a Compose back stack ([AppNavigator]). There is nothing for a second
 * Activity to be here: the vault is six screens deep and every transition between them is an
 * authored spring, which an Activity transition cannot be.
 *
 * ## Edge to edge, and why the bars are transparent
 *
 * `DESIGN.md` §5.1 — dark is the primary mode because this app's most important hour is 2–4am. A
 * system bar painted in the platform's own colour at that hour is a bright band across the top
 * of a dim warm room. So both bars are transparent, content draws underneath, and each screen
 * consumes its own insets.
 *
 * The scrims below are the two authored grounds, straight from the generated tokens — the same
 * two values `res/values/colors.xml` transcribes for `windowBackground`, and the only other
 * place in the app where a palette is named outside a composition. [SystemBarStyle.auto] picks
 * between them from the same `uiMode` the theme resolves from, so bar icons stay legible in both
 * palettes without this file branching on a colour itself.
 *
 * ## What else the Activity does
 *
 * Four things, and each of them is here because it has nowhere better to be:
 *
 * - it starts [AppSession] — the session on disk, and the SQLCipher vault behind it — from a
 *   coroutine, *after* the first frame (`TECH.md` C1, and the KDoc on [AppBootstrap]);
 * - it puts [AppVaultHost]'s state in front of the screens, which is how `ui.VaultScreens` stops
 *   rendering a permanently empty vault;
 * - it offers sign-in once, on a device that has never held a vault. That is not a gate on
 *   reading — see [AppSignIn], which is explicit about the difference;
 * - it renders the vault-unavailable face when the open failed. That open used to run inside
 *   the `LaunchedEffect` below with no catch, so a full disk or a Keystore hiccup was a crash on
 *   every launch. `AppSession` now catches it and exposes [AppSession.vaultFailure]; this is
 *   where it becomes a screen with the crisis resources and an export still on it.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val lightScrim = AvColours.light.ground.toColor().toArgb()
        val darkScrim = AvColours.dark.ground.toColor().toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(lightScrim, darkScrim),
            navigationBarStyle = SystemBarStyle.auto(lightScrim, darkScrim),
        )
        super.onCreate(savedInstanceState)

        setContent {
            val session = rememberAppSession()

            // Behind the first frame, never in front of it. `AppSession.start` reads the session
            // file and then opens the SQLCipher vault, both on Dispatchers.IO; the composition
            // above has already drawn by the time either finishes. It does not throw: every
            // failure lands in `session.vaultFailure` and is rendered below.
            LaunchedEffect(session) {
                // The Activity holds the session so `onResume` can pulse the clock and ask for a
                // sync; nothing else outside the composition needs it.
                live = session
                session.start()
                // Then, for the life of the composition, whatever the auth layer decides on its
                // own — an adopted identity after a claim, a rejected refresh. Never returns.
                session.follow()
            }

            var skippedSignIn by rememberSaveable { mutableStateOf(false) }
            // A claim that was refused keeps the sign-in screen up past the moment the phone
            // became signed in, so the sentence saying why is seen. See `AppSignIn`.
            var claimOutstanding by rememberSaveable { mutableStateOf(false) }

            val host = rememberAppVaultHost(session)
            val actions = rememberAppVaultActions(host)

            val failure = session.vaultFailure
            if (failure != null && session.vault == null) {
                // The vault did not open. Not a crash, not an empty vault: a face of its own,
                // with "try again", the crisis resources and an export on it.
                AvTheme {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(AvTheme.colours.ground.toColor()),
                    ) {
                        VaultUnavailableFlow(session = session, failure = failure)
                    }
                }
            } else if (
                ((session.neverHadAVault || session.awaitingServerVault) && !skippedSignIn) ||
                claimOutstanding
            ) {
                // A device with no vault on it — or one signed in over a vault no server has
                // issued, which a refused claim leaves behind and which nothing else resolves.
                // See `AppSignIn` — this is not a sign-in wall: it is dismissible, the vault is
                // open behind it, and it stops showing the moment the account holds a vault the
                // server issued.
                AvTheme {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(AvTheme.colours.ground.toColor()),
                    ) {
                        AppSignIn(
                            session = session,
                            onSkip = { skippedSignIn = true },
                            onClaimOutstanding = { claimOutstanding = it },
                        )
                    }
                }
            } else {
                // The screens read the vault from these two, and `appScreens()` — evaluated
                // inside AppRoot, under these providers — is the single wiring point.
                CompositionLocalProvider(
                    LocalVaultContent provides host.content,
                    LocalVaultActions provides actions,
                ) {
                    AppRoot()
                }
            }
        }
    }

    /**
     * Coming back to the app.
     *
     * Two pulses, both cheap and neither blocking: a reveal fires by the *clock*, so the query's
     * `now` is refreshed or a birthday message would stay hidden until something else happened to
     * invalidate it; and an expedited sync is asked for, because the owner is here and whatever
     * they did on another device should be arriving.
     */
    override fun onResume() {
        super.onResume()
        val graph = live?.vault ?: return
        // Already open — `AppBootstrap.openVault` touched it on Dispatchers.IO — so this is a
        // StateFlow assignment, not a database open.
        graph.repository.refreshNow()
        VaultWork.syncNow(this)
    }

    /** Set by the composition on its first pass. Read only from [onResume], on the main thread. */
    private var live: AppSession? = null
}
