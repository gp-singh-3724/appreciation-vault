package com.example.vault.shared.sync

import com.example.vault.shared.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncCursorTest {

    @Test
    fun round_trips_through_the_opaque_encoding() {
        val cursor = SyncCursor(epoch = 7, updatedAt = at(1_757_000_000_123L), id = "item-42")
        val decoded = SyncCursorCodec.decode(cursor.encode())
        assertEquals(cursor, decoded)
    }

    @Test
    fun encoding_is_url_safe_and_carries_no_readable_structure() {
        val encoded = SyncCursor(1, at(0), "item-1").encode()
        assertTrue(encoded.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertFalse(encoded.contains("item-1"))
    }

    @Test
    fun a_cursor_this_build_did_not_write_decodes_to_null_rather_than_throwing() {
        // A device whose cursor cannot be parsed must full-resync, not crash on every wake-up.
        assertNull(SyncCursorCodec.decode("not-a-cursor"))
        assertNull(SyncCursorCodec.decode(""))
        assertNull(SyncCursorCodec.decode(null))
        assertNull(SyncCursorCodec.decode("!!!!"))
    }

    @Test
    fun base64_round_trips_every_tail_length() {
        // 1, 2 and 0 bytes over a group are the three cases a hand-rolled encoder gets wrong.
        for (size in 0..8) {
            val bytes = ByteArray(size) { (it * 37 + 11).toByte() }
            val encoded = SyncCursorCodec.base64UrlEncode(bytes)
            val decoded = SyncCursorCodec.base64UrlDecode(encoded)
            assertTrue(bytes.contentEquals(decoded), "round trip failed at size $size")
        }
    }

    @Test
    fun is_after_is_a_row_constructor_comparison_not_two_anded_ones() {
        val cursor = SyncCursor(1, at(1_000), "item-m")

        // Same timestamp, larger id: MUST be after. `updated_at > u AND id > i` gets this right,
        // but the same query drops the next case.
        assertTrue(cursor.isAfter(at(1_000), "item-z"))

        // Later timestamp, SMALLER id. A naive `updated_at > u AND id > i` returns false here and
        // the row is lost forever. The row constructor returns true.
        assertTrue(cursor.isAfter(at(1_001), "item-a"))

        // The cursor row itself is never re-delivered.
        assertFalse(cursor.isAfter(at(1_000), "item-m"))
        assertFalse(cursor.isAfter(at(1_000), "item-a"))
        assertFalse(cursor.isAfter(at(999), "item-z"))
    }

    @Test
    fun ordering_is_epoch_then_stamp_then_id() {
        val a = SyncCursor(1, at(100), "b")
        val b = SyncCursor(1, at(100), "c")
        val c = SyncCursor(1, at(200), "a")
        val d = SyncCursor(2, at(0), "a")

        assertTrue(a < b)
        assertTrue(b < c)
        assertTrue(c < d, "a newer epoch always sorts after, whatever the stamp says")
    }
}
