package com.example.vault

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **Half-written words are not lost** — not by turning the phone, not by leaving the app, not by
 * the app's own Close.
 *
 * This is the same promise as [ANoteSurvivesAProcessRestartTest], one step earlier in the flow. A
 * vault that keeps everything you finish and drops everything you were in the middle of is a vault
 * that punishes being interrupted, and the person this product is for — writing about someone who
 * has died, at 3am, on a phone — is interrupted constantly.
 *
 * ## Three different mechanisms, which is why this is three assertions and not one
 *
 * Each of the events below is carried by a *different* piece of machinery, and each has failed on
 * its own in real apps:
 *
 * - **Rotation.** `MainActivity` declares `orientation|screenSize|screenLayout|density|fontScale`
 *   in `configChanges`, so the platform hands the change to the running Activity and Compose
 *   relayouts in place. What must survive is the composition.
 * - **Recreation.** The Activity being destroyed and rebuilt with its saved instance state — what
 *   the system does under memory pressure, and what a configuration change *not* in that list
 *   does. What must survive is `rememberSaveable`, the navigator's `listSaver`, and
 *   `VaultFlowState`'s.
 * - **The app's own Close.** `ComposeItemScreen` holds its draft in `rememberSaveable`, and
 *   closing the composer takes the composable out of the composition, which takes its saved state
 *   with it. The words survived rotation, survived backgrounding and survived `am kill`, and were
 *   lost only on the one path the app itself offers. `VaultScreens.AddYourOwn` fixes that with a
 *   `SaveableStateHolder` keyed by kind; this is the test of that fix.
 *
 * ## Why none of this is a JVM test
 *
 * There is no Activity on the JVM, no saved instance state, no configuration, and no
 * `SaveableStateRegistry` behind a real window. Every one of the three mechanisms above is a
 * device fact, and a unit test of `ComposeItemScreen` would be asking a pure function whether it
 * remembers something across an event that cannot happen to it.
 */
@RunWith(AndroidJUnit4::class)
class HalfWrittenWordsAreNotLostTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun aHalfWrittenNoteSurvivesRotationRecreationBackgroundingAndClose() {
        aWipedVaultWithAnIdentity()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.writeSomethingYouDid(DRAFT)
            compose.assertStillWritten("as it was typed")

            // ── the phone is turned ───────────────────────────────────────────────────────────
            //
            // Best effort on purpose. API 36 lets a large-screen device decline an orientation
            // request outright, and a test that failed on a tablet would be reporting the
            // emulator's form factor rather than a lost draft. The assertion is about the words
            // either way, and the recreation below is the strictly harder case — a rotation this
            // app *handles* cannot lose more state than a rebuild it has to be restored from.
            scenario.turn(
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                Configuration.ORIENTATION_LANDSCAPE,
            )
            compose.assertStillWritten("after the phone was turned on its side")

            scenario.turn(
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                Configuration.ORIENTATION_PORTRAIT,
            )
            compose.assertStillWritten("after it was turned back")

            // ── the Activity is destroyed and rebuilt from its saved state ────────────────────
            scenario.recreate()
            compose.assertStillWritten("after the Activity was destroyed and recreated")
            compose.onNode(hasContentDescription(Words.keepThis)).assertExists()

            // ── the app is left and come back to ──────────────────────────────────────────────
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.assertStillWritten("after the app was left and come back to")

            // ── the composer is closed, and the same one opened again ─────────────────────────
            //
            // The one path that used to lose everything, and the only one with no system event
            // behind it to blame.
            compose.tap(Words.CLOSE)
            compose.tap(Words.addSomethingYouDid)
            compose.assertStillWritten("after the composer was closed and opened again")

            // Put the keyboard down while there is still an Activity to put it down through.
            // This method ends on purpose with a focused field and a draft in it — that is the
            // assertion — but the soft keyboard belongs to the system, not to this process, and
            // a run that ends with it up lays out the *next* test's first screen against a
            // keyboard it never asked for. Tidying, so a failure here must not fail the test.
            runCatching { Espresso.closeSoftKeyboard() }
        }
    }

    /**
     * Ask for an orientation and give the platform a moment to deliver it.
     *
     * Never asserts that it arrived — see the comment at the call site.
     */
    private fun ActivityScenario<MainActivity>.turn(requested: Int, expected: Int) {
        onActivity { it.requestedOrientation = requested }
        runCatching {
            OnDevice.awaitTrue(
                timeoutMs = TURN_TIMEOUT_MS,
                describe = { "the device to report orientation $expected" },
            ) {
                var actual = Configuration.ORIENTATION_UNDEFINED
                onActivity { actual = it.resources.configuration.orientation }
                actual == expected
            }
        }
        compose.waitForIdle()
    }

    private companion object {
        const val TURN_TIMEOUT_MS = 5_000L
    }
}

/**
 * The words are still in the field.
 *
 * `hasText` reads both the drawn text and a field's editable text, so this is the same question
 * for a label and for a half-typed draft — and it involves no copy at all, because the string it
 * looks for is [DRAFT], which this file wrote.
 */
private fun ComposeTestRule.assertStillWritten(occasion: String) {
    OnDevice.awaitTrue(
        timeoutMs = 10_000,
        describe = { "the draft to still be in the composer $occasion" },
    ) { isSaying(DRAFT) }
}

/**
 * Half a sentence: digitless, and recognisably unfinished.
 *
 * This draft is never kept, so it must never read like something the vault holds. It is
 * file-private rather than a parameter because `assertStillWritten` reads better at five call
 * sites without one, and there is exactly one draft in this test.
 */
private const val DRAFT = "I keep meaning to write down the thing you said in the car park about"
