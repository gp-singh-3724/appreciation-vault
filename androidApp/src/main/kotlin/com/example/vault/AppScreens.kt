package com.example.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.vault.android.design.AvCard
import com.example.vault.android.design.AvCardDefaults
import com.example.vault.android.design.AvSpace
import com.example.vault.android.design.AvTheme
import com.example.vault.android.design.toColor
import com.example.vault.android.ui.vaultScreens

/**
 * What each destination renders.
 *
 * ## Why the screens arrive through an interface
 *
 * The app module owns the shell — theme, back stack, transitions, window — and the screens are
 * built beside it, against the same tokens. Wiring the shell directly to each screen composable
 * would make those two things one compilation unit and one merge conflict; worse, it would put
 * the repository plumbing every screen needs (a `ReaderThread`, a `Voices`, a list of crisis
 * resources) into [MainActivity], which is the wrong place for it to live and the wrong place
 * for it to be tested.
 *
 * So the shell depends on this interface and nothing else. Exactly one function — [appScreens]
 * at the bottom of this file — knows what implements it.
 *
 * Every method takes the [AppNavigator] rather than a bag of callbacks, so a screen that grows a
 * new exit does not change this interface.
 */
interface AppScreens {

    /**
     * The vault. Empty state or moment of need, decided against the local database rather than
     * by the route — see the KDoc on [AvDestination.Home].
     */
    @Composable
    fun Home(navigator: AppNavigator)

    /** One message at a time. Never a scrolling wall (`DESIGN.md` §8.3). */
    @Composable
    fun Reader(destination: AvDestination.Reader, navigator: AppNavigator)

    /** The people who have written. */
    @Composable
    fun People(navigator: AppNavigator)

    /** The reveal ceremony (`DESIGN.md` §7). */
    @Composable
    fun Reveal(destination: AvDestination.Reveal, navigator: AppNavigator)

    /** Add your own item — four types, one flow. */
    @Composable
    fun AddYourOwn(navigator: AppNavigator)

    /** Crisis resources: quiet, unalarming, one tap away (`DESIGN.md` §8.4). */
    @Composable
    fun Crisis(navigator: AppNavigator)
}

/**
 * The screens in scope, for anything below the shell that needs to hand off to another one.
 */
val LocalAppScreens = staticCompositionLocalOf<AppScreens> { UnwiredScreens }

/**
 * The default until the screens are wired in.
 *
 * It renders a real [AvCard] in the real palette with real type, and says plainly which screen
 * is missing. That is deliberate: a placeholder that looks like the finished product hides
 * exactly the thing it should be showing, and a blank screen is indistinguishable from a crash.
 *
 * Note what is not here: no spinner, no error chrome, no red. `DESIGN.md` §13 — this app has no
 * alarm states.
 */
object UnwiredScreens : AppScreens {
    @Composable override fun Home(navigator: AppNavigator) = NotWiredYet("the vault")

    @Composable override fun Reader(destination: AvDestination.Reader, navigator: AppNavigator) =
        NotWiredYet("the reader")

    @Composable override fun People(navigator: AppNavigator) = NotWiredYet("the people view")

    @Composable override fun Reveal(destination: AvDestination.Reveal, navigator: AppNavigator) =
        NotWiredYet("the reveal")

    @Composable override fun AddYourOwn(navigator: AppNavigator) = NotWiredYet("add your own")

    @Composable override fun Crisis(navigator: AppNavigator) = NotWiredYet("crisis resources")
}

@Composable
private fun NotWiredYet(screen: String) {
    val palette = AvTheme.colours
    Box(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = AvSpace.Component.screenPaddingX),
        contentAlignment = Alignment.Center,
    ) {
        AvCard(
            modifier = Modifier.widthIn(max = AvSpace.Component.cardWidth),
            contentPadding = AvCardDefaults.textPadding,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AvSpace.sm)) {
                BasicText(
                    text = "Not built yet",
                    style = AvTheme.type.eyebrow.copy(color = palette.inkDim.toColor()),
                )
                BasicText(
                    text = "This is where $screen goes.",
                    style = AvTheme.type.prose.copy(color = palette.ink.toColor()),
                )
            }
        }
    }
}

/**
 * ── THE ONE WIRING POINT ─────────────────────────────────────────────────────────────────────
 *
 * The real screens: `com.example.vault.android.ui.VaultScreens`, which renders every destination
 * against the vault state on `LocalVaultContent` / `LocalVaultActions`. With no host providing
 * those, the vault is empty — which is the empty state, and the right thing to show.
 *
 * [UnwiredScreens] above stays as the honest placeholder for the one destination still unbuilt
 * (the reveal), and as the default of [LocalAppScreens].
 *
 * This is the only edit the shell needed; [MainActivity], [AppRoot] and the transitions do not
 * change.
 */
@Composable
fun appScreens(): AppScreens = vaultScreens()
