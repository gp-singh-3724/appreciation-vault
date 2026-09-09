package com.example.vault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.example.vault.android.design.AvMotion
import com.example.vault.android.design.AvTheme
import com.example.vault.android.design.LocalAvReduceMotion
import com.example.vault.android.design.spec
import com.example.vault.android.design.toColor
import com.example.vault.shared.design.generated.AvCeremonyIntensity

/**
 * The shell: theme, ground, back stack, and the motion between destinations.
 *
 * Everything visible below this is a screen. Everything invisible above it — the window, edge to
 * edge, the system bars — is [MainActivity].
 */
@Composable
fun AppRoot(
    screens: AppScreens = appScreens(),
    navigator: AppNavigator = rememberAppNavigator(),
) {
    AvTheme {
        val palette = AvTheme.colours

        // The system back gesture, honoured (`DESIGN.md` §2). Disabled at the root so the
        // gesture falls through to the Activity and closes the app, which is what the platform's
        // muscle memory expects — swallowing it would leave someone trapped in the vault.
        BackHandler(enabled = navigator.canPop) { navigator.pop() }

        CompositionLocalProvider(LocalAppScreens provides screens) {
            AppNavHost(
                navigator = navigator,
                screens = screens,
                modifier = Modifier
                    .fillMaxSize()
                    // The ground is painted once, here. A screen that paints its own background
                    // is either agreeing with this one or fighting it.
                    .background(palette.ground.toColor()),
            )
        }
    }
}

/**
 * One destination on screen at a time, with the transition the destination asks for.
 *
 * ## The motion
 *
 * `DESIGN.md` §6: cards move like paper being moved, not like screens sliding — momentum and
 * settling, around 300–450ms, *"deliberately unhurried. Speed reads as an interface; weight
 * reads as an object."* So:
 *
 * - the springs are the authored ones (`cardAdvance` going forward, `cardSettle` coming back),
 *   read through [spec] so the mass correction in the token is never bypassed;
 * - the lateral travel is a *fraction* of the width, not the whole width. A full-width slide is
 *   a screen changing; a short one is an object being moved;
 * - the outgoing screen moves a shorter distance than the incoming one arrives, which is what
 *   reads as depth rather than as a carousel;
 * - a sheet rises and is put back down, on the `sheet` spring;
 * - the root cross-fades. Nothing slides in from nowhere at the bottom of the stack.
 *
 * ## Reduce Motion
 *
 * §6 again: *"A full ceremony is genuinely harmful with a vestibular disorder. The reduced
 * variant must still feel like an occasion — a cross-fade with held timing, not a disabled
 * feature."* Under Reduce Motion every transition here becomes the authored cross-fade at
 * `AvMotion.Reduced.crossFadeMs`. Translation is dropped entirely rather than shortened: a
 * shortened slide is still a slide, and it is the movement itself that causes harm.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun AppNavHost(
    navigator: AppNavigator,
    screens: AppScreens,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalAvReduceMotion.current

    AnimatedContent(
        targetState = navigator.current,
        modifier = modifier,
        label = "destination",
        transitionSpec = {
            val move = navigator.lastMove
            // The screen that MOVES is the one being pushed on the way in and the one being
            // popped on the way out — so a sheet slides back down when it is dismissed instead
            // of fading while the vault behind it slides.
            val moving = if (move == AvMove.Forward) targetState else initialState
            transitionFor(
                presentation = moving.presentation,
                move = move,
                reduceMotion = reduceMotion,
            )
        },
    ) { destination ->
        Box(Modifier.fillMaxSize()) {
            when (destination) {
                AvDestination.Home -> screens.Home(navigator)
                AvDestination.People -> screens.People(navigator)
                AvDestination.AddYourOwn -> screens.AddYourOwn(navigator)
                AvDestination.Crisis -> screens.Crisis(navigator)
                is AvDestination.Reader -> screens.Reader(destination, navigator)
                is AvDestination.Reveal -> {
                    // The ceremony's intensity is a token, not a branch inside the flow
                    // (`DESIGN.md` §7.1). It is provided here so the reveal is written once and
                    // reads its own numbers — which is what makes Stage 2's "someone going
                    // through a hard time" a configuration rather than a second animation.
                    CompositionLocalProvider(
                        com.example.vault.android.design.LocalAvCeremonyIntensity
                            provides ceremonyIntensityFor(destination),
                    ) {
                        screens.Reveal(destination, navigator)
                    }
                }
            }
        }
    }
}

/**
 * Which ceremony a reveal gets.
 *
 * The occasion lives on the `Collection` row (`FEATURES.md` §3), which the reveal screen reads
 * from the local database — the shell has only an id. Until that lookup is wired, this returns
 * the token default, which is `FULL`: birthday, and all of v1. The moment the collection is in
 * hand the right call is `AvCeremony.forOccasion(collection.occasion)`.
 */
private fun ceremonyIntensityFor(
    @Suppress("UNUSED_PARAMETER") destination: AvDestination.Reveal,
): AvCeremonyIntensity = com.example.vault.android.design.AvCeremony.default

/**
 * The transition for one move.
 *
 * @param presentation how the *incoming* destination arrives.
 * @param move whether this is a push or a pop, so a pop plays the push in reverse instead of
 *   looking like a second forward step.
 */
private fun transitionFor(
    presentation: AvPresentation,
    move: AvMove,
    reduceMotion: Boolean,
): ContentTransform {
    if (reduceMotion) {
        val fade = tween<Float>(AvMotion.Reduced.crossFadeMs)
        return fadeIn(fade) togetherWith fadeOut(fade)
    }

    val forward = move == AvMove.Forward
    val arriving = if (forward) AvMotion.cardAdvance else AvMotion.cardSettle
    val leaving = if (forward) AvMotion.cardSettle else AvMotion.cardAdvance

    return when (presentation) {
        AvPresentation.Root -> {
            fadeIn(arriving.spec()) togetherWith fadeOut(leaving.spec())
        }

        AvPresentation.Push -> {
            // A sixth of the width in, an eighth of the width out. Paper being moved across a
            // desk, not a page turning.
            val inFrom = if (forward) 1 else -1
            val outTo = if (forward) -1 else 1
            slideInHorizontally(arriving.spec()) { width -> inFrom * width / 6 }
                .plus(fadeIn(arriving.spec()))
                .togetherWith(
                    slideOutHorizontally(leaving.spec()) { width -> outTo * width / 8 }
                        .plus(fadeOut(leaving.spec())),
                )
        }

        AvPresentation.Sheet -> {
            // Rises from below and is put back down. The `sheet` spring is the slowest
            // non-ceremony spring in the set (448ms to settle) — a thing with weight being
            // lifted, which is the right register for crisis resources.
            //
            // The screen underneath only fades, and only a little: it has not gone anywhere,
            // and this is deliberately not a page transition.
            val spring = AvMotion.sheet
            if (forward) {
                slideInVertically(spring.spec()) { height -> height / 3 }
                    .plus(fadeIn(spring.spec()))
                    .togetherWith(fadeOut(spring.spec()))
            } else {
                fadeIn(spring.spec())
                    .togetherWith(
                        slideOutVertically(spring.spec()) { height -> height / 3 }
                            .plus(fadeOut(spring.spec())),
                    )
            }
        }
    }
}
