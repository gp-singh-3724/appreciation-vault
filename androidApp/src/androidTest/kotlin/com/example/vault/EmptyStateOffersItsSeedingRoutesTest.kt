package com.example.vault

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.shared.design.generated.AvMode
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.model.AddKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The most important screen in the app offers three ways out of it, and all three work.
 *
 * `DESIGN.md` §8.1 puts the empty state first in priority order, and `EmptyStateScreen`'s own
 * KDoc says why this test exists in this shape:
 *
 * > a tap target that silently does nothing here reads as a broken app … **Rendered is not the
 * > same as works.**
 *
 * That is not a hypothetical. The row this app shipped with — *"Write for someone else"*, fully
 * styled, chevron, accent tint — was wired to `{}`, because a host hands the screen a `() ->
 * Unit` and an empty lambda is indistinguishable from a working one. So this asserts three
 * separate things about each route, in ascending order of what they actually prove:
 *
 * 1. it is drawn, and drawn where a finger can reach it;
 * 2. it carries a click action, so a screen-reader user has something to activate;
 * 3. **tapping it dispatches the right `AddKind`** — which is the one a `{}` handler fails.
 */
@RunWith(AndroidJUnit4::class)
class EmptyStateOffersItsSeedingRoutesTest {

    @get:Rule
    val compose = createComposeRule()

    /**
     * The three routes, in the order the screen puts them and for the reason it puts them there:
     * *"ordered by how little each one asks"* — a photo (no writing at all), then somebody
     * else's words, then a line about something you did.
     */
    private val seedingRoutes = listOf(
        AddKind.PHOTO to
            "${VaultCopy.EMPTY_PHOTO_LABEL}. ${VaultCopy.EMPTY_PHOTO_SUB}",
        AddKind.SAVED_MESSAGE to
            "${VaultCopy.EMPTY_SAVED_LABEL}. ${VaultCopy.EMPTY_SAVED_SUB}",
        AddKind.MILESTONE to
            "${VaultCopy.EMPTY_MILESTONE_LABEL}. ${VaultCopy.EMPTY_MILESTONE_SUB}",
    )

    @Test
    fun eachSeedingRouteIsDrawnClickableAndDispatchesItsOwnKind() {
        val seeded = mutableListOf<AddKind>()

        compose.setContent {
            Surface("EmptyState") {
                EmptyStateScreen(onSeed = { seeded += it }, onWriteForSomeoneElse = null)
            }.Render(mode = AvMode.DARK)
        }

        for ((kind, description) in seedingRoutes) {
            val row = compose.onNodeWithContentDescription(description)
            row.assertIsDisplayed()
            row.assertHasClickAction()
            row.performClick()
        }

        assertEquals(
            "Each seeding route must reach the host with its own AddKind. A route wired to a " +
                "no-op — which is how the fourth one shipped — produces exactly this failure.",
            seedingRoutes.map { it.first },
            seeded,
        )
    }

    /**
     * The screen says what it is, and says nothing about how much is missing.
     *
     * `DESIGN.md` §13 forbids progress chrome as firmly as it forbids counters — *"a vault is not
     * a thing you complete"* — and this is the screen where a completion meter would feel most
     * natural to add.
     */
    @Test
    fun theEmptyStateIsASeedingFlowAndNotAShrug() {
        compose.setContent {
            Surface("EmptyState") {
                EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = null)
            }.Render(mode = AvMode.DARK)
        }

        val printed = compose.everyNode().flatMap { it.spokenAndPrinted() }

        for (expected in listOf(VaultCopy.EMPTY_HEADLINE, VaultCopy.EMPTY_BODY)) {
            if (printed.none { it.contains(expected) }) {
                throw AssertionError(
                    "The empty state did not render \"$expected\". What it rendered: $printed",
                )
            }
        }
    }

    /**
     * The fourth route is drawn only when there is somewhere for it to go.
     *
     * This build carries no origin for the organizer flow (`VaultScreens.COLLECTION_WEB_ORIGIN`
     * is null and says at length why), so the honest rendering is **no row** — and the moment
     * one exists, the row comes back. Both directions are asserted, because a test that only
     * checks the row is absent would keep passing after somebody deleted the feature.
     */
    @Test
    fun theGiftRouteIsDrawnOnlyWhenSomethingCanTakeTheTap() {
        val destination = mutableStateOfNullableHandler()

        compose.setContent {
            Surface("EmptyState") {
                EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = destination.value)
            }.Render(mode = AvMode.DARK)
        }

        val description = "${VaultCopy.EMPTY_WRITE_LABEL}. ${VaultCopy.EMPTY_WRITE_SUB}"

        compose.waitForIdle()
        compose.onNodeWithContentDescription(description).assertDoesNotExistWithReason(
            "Nothing in this build can open the organizer flow, so a fully styled tappable card " +
                "for it is the exact failure EmptyStateScreen's KDoc describes.",
        )

        var tapped = false
        compose.runOnUiThread { destination.value = { tapped = true } }
        compose.waitForIdle()

        val row = compose.onNodeWithContentDescription(description)
        row.assertIsDisplayed()
        row.performClick()
        if (!tapped) {
            throw AssertionError("The gift route was drawn but its handler was never called.")
        }
    }
}

private fun mutableStateOfNullableHandler() =
    androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null)

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistWithReason(
    reason: String,
) {
    val found = runCatching { fetchSemanticsNode() }.isSuccess
    if (found) throw AssertionError(reason)
}
