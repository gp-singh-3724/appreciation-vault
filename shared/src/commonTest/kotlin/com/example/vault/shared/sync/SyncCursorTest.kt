package com.example.vault.shared.sync

import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.stampAt
import com.example.vault.shared.stampMicros
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncCursorTest {

    @Test
    fun round_trips_through_the_opaque_encoding() {
        val cursor = SyncCursor(epoch = 7, updatedAt = stampAt(1_757_000_000_123L), id = "item-42")
        val decoded = SyncCursorCodec.decode(cursor.encode())
        assertEquals(cursor, decoded)
    }

    @Test
    fun encoding_is_url_safe_and_carries_no_readable_structure() {
        val encoded = SyncCursor(1, stampAt(0), "item-1").encode()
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
        val cursor = SyncCursor(1, stampAt(1_000), "item-m")

        // Same timestamp, larger id: MUST be after. `updated_at > u AND id > i` gets this right,
        // but the same query drops the next case.
        assertTrue(cursor.isAfter(stampAt(1_000), "item-z"))

        // Later timestamp, SMALLER id. A naive `updated_at > u AND id > i` returns false here and
        // the row is lost forever. The row constructor returns true.
        assertTrue(cursor.isAfter(stampAt(1_001), "item-a"))

        // The cursor row itself is never re-delivered.
        assertFalse(cursor.isAfter(stampAt(1_000), "item-m"))
        assertFalse(cursor.isAfter(stampAt(1_000), "item-a"))
        assertFalse(cursor.isAfter(stampAt(999), "item-z"))
    }

    @Test
    fun ordering_is_epoch_then_stamp_then_id() {
        val a = SyncCursor(1, stampAt(100), "b")
        val b = SyncCursor(1, stampAt(100), "c")
        val c = SyncCursor(1, stampAt(200), "a")
        val d = SyncCursor(2, stampAt(0), "a")

        assertTrue(a < b)
        assertTrue(b < c)
        assertTrue(c < d, "a newer epoch always sorts after, whatever the stamp says")
    }

    // -----------------------------------------------------------------------------------------
    // The stamp is the server's, at the server's precision
    // -----------------------------------------------------------------------------------------

    /**
     * The failure this guards: a cursor that passed through the millisecond [Timestamp] went back
     * to the server as `.123000`, the server re-delivered every row in that millisecond, and the
     * client — seeing its own cursor come back — stopped with the tail of a reveal never applied.
     */
    @Test
    fun the_servers_stamp_travels_verbatim_through_the_cursor() {
        val wire = "2026-09-08T10:00:00.123456+00:00"
        val cursor = SyncCursor(7, ServerStamp.parse(wire), "item-42")

        val decoded = assertNotNull(SyncCursorCodec.decode(cursor.encode()))

        assertEquals(wire, decoded.updatedAt.wire, "not a single character may change in transit")
        assertEquals(cursor, decoded)
    }

    @Test
    fun stamps_one_microsecond_apart_are_ordered_and_distinct() {
        val earlier = ServerStamp.parse("2026-09-08T10:00:00.123456+00:00")
        val later = ServerStamp.parse("2026-09-08T10:00:00.123457+00:00")

        assertTrue(earlier < later)
        assertNotEquals(earlier, later)
        assertTrue(SyncCursor(1, earlier, "z").isAfter(later, "a"))
        assertFalse(SyncCursor(1, later, "a").isAfter(earlier, "z"))

        // The millisecond view cannot tell them apart. That is the whole reason the cursor and the
        // ordering never go through it.
        assertEquals(earlier.toTimestamp(), later.toTimestamp())
        assertEquals(Timestamp.parse("2026-09-08T10:00:00.123Z"), earlier.toTimestamp())
    }

    @Test
    fun the_same_instant_in_two_spellings_is_one_stamp() {
        val zulu = ServerStamp.parse("2026-09-08T10:00:00.123456Z")
        val offset = ServerStamp.parse("2026-09-08T10:00:00.123456+00:00")
        val shifted = ServerStamp.parse("2026-09-08T15:30:00.123456+05:30")

        assertEquals(zulu, offset)
        assertEquals(zulu, shifted)
        assertEquals(0, zulu.compareTo(shifted))
        assertEquals("2026-09-08T10:00:00.123456+00:00", offset.wire, "but the text is kept as given")
        assertEquals("2026-09-08T15:30:00.123456+05:30", shifted.wire)
    }

    @Test
    fun lexical_order_of_the_key_is_instant_order() {
        // Different widths on the wire; the same width in the key, so a plain string compare is
        // a correct instant compare — which is what lets the client merge streams in server order.
        val stamps = listOf(
            "2026-09-08T10:00:01Z",
            "2026-09-08T10:00:00.9Z",
            "2026-09-08T10:00:00.123456+00:00",
            "2026-09-08T10:00:00.123457+00:00",
            "2026-09-08T09:59:59.999999+00:00",
        ).map { ServerStamp.parse(it) }

        val byKey = stamps.sortedBy { it.key }
        assertEquals(
            listOf(
                "2026-09-08T09:59:59.999999+00:00",
                "2026-09-08T10:00:00.123456+00:00",
                "2026-09-08T10:00:00.123457+00:00",
                "2026-09-08T10:00:00.9Z",
                "2026-09-08T10:00:01Z",
            ),
            byKey.map { it.wire },
        )
        assertTrue(byKey.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun a_microsecond_stamp_survives_the_codec_at_full_precision() {
        val stamp = stampMicros(500_028L)
        val decoded = assertNotNull(SyncCursorCodec.decode(SyncCursor(1, stamp, "x").encode()))
        assertEquals("1970-01-01T00:00:00.500028+00:00", decoded.updatedAt.wire)
        assertTrue(decoded.updatedAt > stampMicros(500_027L))
        assertTrue(decoded.updatedAt < stampMicros(500_029L))
    }

    /**
     * Cursors written by builds before this one carried a millisecond rendering. They must still
     * decode — a cursor that stops decoding is a full resync for every device in the field — and
     * resuming from one costs at most a few re-delivered rows.
     */
    @Test
    fun a_cursor_written_by_a_millisecond_build_still_decodes() {
        val legacy = SyncCursorCodec.base64UrlEncode(
            """{"e":3,"u":"2026-09-08T10:00:00.123Z","i":"item-9"}""".encodeToByteArray(),
        )
        val decoded = assertNotNull(SyncCursorCodec.decode(legacy))
        assertEquals(3L, decoded.epoch)
        assertEquals("item-9", decoded.id)
        assertEquals(stampAt(Timestamp.parse("2026-09-08T10:00:00.123Z").epochMillis), decoded.updatedAt)
    }
}
