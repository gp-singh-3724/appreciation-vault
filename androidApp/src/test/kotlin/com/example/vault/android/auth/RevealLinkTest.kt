package com.example.vault.android.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The secret out of whatever was pasted.
 *
 * The recipient pastes what they have — the link, the message around it, the tail of it — and a
 * stray space or a full stop must not turn a real link into "that link did not match", which a
 * person reads as the messages being gone.
 */
class RevealLinkTest {

    /** What `app.mint_secret()` produces: 64 lowercase hex characters. */
    private val secret = "0123456789abcdef".repeat(4)

    @Test
    fun `the whole link`() {
        assertEquals(secret, RevealLink.tokenOf("https://example.test/r/$secret"))
    }

    @Test
    fun `the read-only vault link claims too`() {
        assertEquals(secret, RevealLink.tokenOf("https://example.test/v/$secret"))
    }

    @Test
    fun `a link pasted with the message around it, and a full stop after it`() {
        val pasted = "Happy birthday! Open this when you are ready: https://example.test/r/$secret.\nLove, R"
        assertEquals(secret, RevealLink.tokenOf(pasted))
    }

    @Test
    fun `a query string or fragment does not become part of the secret`() {
        assertEquals(secret, RevealLink.tokenOf("https://example.test/r/$secret?utm=x#top"))
        assertEquals(secret, RevealLink.tokenOf("https://example.test/r/$secret/"))
    }

    @Test
    fun `only the tail, with whitespace around it`() {
        assertEquals(secret, RevealLink.tokenOf("  $secret \n"))
    }

    @Test
    fun `a handover code is normalised the way the web normalises it`() {
        // Written for a human: prefix, groups, and the four confusable letters typed wrong.
        val typed = "avh-o1i2-l3ab-cdef-ghjk-mnpq-rstv"
        assertEquals("0112" + "13AB" + "CDEF" + "GHJK" + "MNPQ" + "RSTV", RevealLink.tokenOf(typed))
    }

    @Test
    fun `the prefix is stripped by length, not by its letters alone`() {
        // A 24-character body that happens to begin AVH is a whole code, not a labelled one.
        val body = "AVH" + "0123456789ABCDEFGHJKM"
        assertEquals(24, body.length)
        assertEquals(body, RevealLink.tokenOf(body))
    }

    @Test
    fun `nothing secret-shaped is nothing`() {
        assertNull(RevealLink.tokenOf(""))
        assertNull(RevealLink.tokenOf("https://example.test/r/"))
        assertNull(RevealLink.tokenOf("https://example.test/r/too-short"))
        assertNull(RevealLink.tokenOf("just some words somebody typed"))
    }
}
