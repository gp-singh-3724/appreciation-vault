package com.example.vault.android.ui.model

import com.example.vault.VaultLoad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The screens' half of the cold-start bug.
 *
 * `VaultLoadTest` pins the *host*: that it starts at [VaultLoad.UNKNOWN] and only a real emission
 * of `repo.hasContent` moves it. That was already true, and the empty state still appeared on
 * every cold start of a populated vault — because the one line that put the host's state in front
 * of a screen flattened three values into `hasAnything: Boolean`, and `VaultScreens.Home` branched
 * on the boolean. UNKNOWN and EMPTY arrived at the same `else`.
 *
 * So the distinction has to survive the crossing, and it can only survive it if the flat form is
 * *derived* rather than constructible. These tests hold that: [VaultContent] carries the three
 * values, its default is the unread one, and `hasAnything` cannot be set independently of them.
 *
 * What this cannot reach is the branch itself — `Home` is a composable and this module has no
 * Compose test runtime. The invariant below is the part that is testable on the JVM, and it is
 * the part that makes the branch above it possible to write correctly.
 */
class VaultContentLoadTest {

    /** A composition with no host holds this. It is not an empty vault; it is an unread one. */
    @Test
    fun `the default is unread, not empty`() {
        assertEquals(VaultLoad.UNKNOWN, VaultContent().load)
    }

    /** The screens can still ask the flat question, and it is false for both non-HAS_ITEMS. */
    @Test
    fun `only HAS_ITEMS says there is something to read`() {
        assertFalse(VaultContent(load = VaultLoad.UNKNOWN).hasAnything)
        assertFalse(VaultContent(load = VaultLoad.EMPTY).hasAnything)
        assertTrue(VaultContent(load = VaultLoad.HAS_ITEMS).hasAnything)
    }

    /**
     * The two states that used to be one.
     *
     * Both answer `hasAnything = false`, and they are still not equal — which is the whole point:
     * a screen that needs to tell "nothing has looked" from "there is nothing" has something to
     * tell them apart *by*, and no constructor that lets a caller lose it on the way.
     */
    @Test
    fun `unread and empty are different values that agree about hasAnything`() {
        val unread = VaultContent(load = VaultLoad.UNKNOWN)
        val empty = VaultContent(load = VaultLoad.EMPTY)

        assertEquals(unread.hasAnything, empty.hasAnything)
        assertTrue(unread != empty, "collapsing these is the bug this type exists to prevent")
    }
}
