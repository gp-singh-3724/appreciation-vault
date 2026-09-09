package com.example.vault.shared.model

import com.example.vault.shared.item
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModelTest {

    private val json = Json { encodeDefaults = true }

    /**
     * `PROMPTS.md` §2 fixes the scaffold at two fields. If this ever round-trips through one
     * string, the one-at-a-time reader and the printed book have both lost the distinction and it
     * is not recoverable from the stored data.
     */
    @Test
    fun the_two_field_scaffold_survives_the_wire() {
        val body = ItemBody(
            whatHappened = "you drove four hours and sat with me and didn't say anything",
            whyItMattered = "that was the right thing",
        )
        val encoded = json.encodeToString(ItemBody.serializer(), body)

        assertTrue(encoded.contains("\"what_happened\""))
        assertTrue(encoded.contains("\"why_it_mattered\""))
        assertEquals(body, json.decodeFromString(ItemBody.serializer(), encoded))
    }

    @Test
    fun an_item_round_trips_with_its_three_state_columns_intact() {
        val original = item("item-1", updatedAt = 1_757_000_000_000L)
            .copy(
                visibility = Visibility.ARCHIVED,
                moderationState = ModerationState.APPROVED,
                revealedAt = Timestamp(1_756_000_000_000L),
                eventDate = CalendarDate(2019, 3, 4),
                eventDatePrecision = EventDatePrecision.DAY,
            )
        val encoded = json.encodeToString(Item.serializer(), original)
        assertEquals(original, json.decodeFromString(Item.serializer(), encoded))

        // Three separate wire fields, not one merged state.
        assertTrue(encoded.contains("\"visibility\""))
        assertTrue(encoded.contains("\"moderation_state\""))
        assertTrue(encoded.contains("\"revealed_at\""))
    }

    @Test
    fun identifiers_serialise_as_bare_strings() {
        assertEquals("\"person-1\"", json.encodeToString(PersonId.serializer(), PersonId("person-1")))
        assertEquals("\"2026-09-08\"", json.encodeToString(CalendarDate.serializer(), CalendarDate(2026, 9, 8)))
        assertEquals("\"22:30\"", json.encodeToString(TimeOfDay.serializer(), TimeOfDay(22, 30)))
    }

    @Test
    fun timestamps_round_trip_through_iso_8601() {
        for (millis in listOf(0L, 1L, 1_757_000_000_123L, 4_102_444_800_000L, -1_000L)) {
            val ts = Timestamp(millis)
            assertEquals(ts, Timestamp.parse(ts.toIso8601()), "failed at $millis")
        }
    }

    @Test
    fun postgres_style_timestamps_parse() {
        // PostgREST emits microsecond precision with a numeric offset; both shapes must work, and
        // both must land on the same instant.
        val z = Timestamp.parse("2026-09-08T10:00:00.123456Z")
        val offset = Timestamp.parse("2026-09-08T15:30:00.123456+05:30")
        assertEquals(z, offset)
        assertEquals("2026-09-08T10:00:00.123Z", z.toIso8601())
    }

    @Test
    fun a_prompt_id_is_never_absent_and_owner_material_gets_a_sentinel() {
        assertEquals(PromptIds.SELF_PHOTO, PromptIds.sentinelFor(ItemType.PHOTO, Provenance.SELF))
        assertEquals(
            PromptIds.IMPORT_SCREENSHOT,
            PromptIds.sentinelFor(ItemType.SAVED_MESSAGE, Provenance.IMPORTED),
        )
        assertTrue(PromptIds.SENTINELS.none { PromptIds.isAnchor(it) })
        assertTrue(PromptIds.ANCHORS.all { PromptIds.isAnchor(it) })
        assertEquals(PromptIds.SHOWED_UP, PromptIds.OFFERED.first())
        assertEquals(PromptIds.SOMETHING_ELSE, PromptIds.OFFERED.last())
    }

    @Test
    fun blocked_is_a_state_and_not_a_kind() {
        // Two columns that can disagree about the most safety-critical fact in the model drift
        // silently. There is exactly one place to look.
        assertTrue(RelationshipKind.entries.none { it.wireName == "blocked" })
        assertTrue(RelationshipState.entries.any { it.wireName == "blocked" })
    }

    @Test
    fun enum_wire_names_match_their_serial_names() {
        // The SQL columns store these strings verbatim, so a drift between the two would make a
        // locally cached row and a freshly pulled one compare unequal.
        assertEquals("\"saved_message\"", json.encodeToString(ItemType.serializer(), ItemType.SAVED_MESSAGE))
        assertEquals("saved_message", ItemType.SAVED_MESSAGE.wireName)
        assertEquals(ItemType.SAVED_MESSAGE, ItemType.fromWireName("saved_message"))
        assertEquals("auto_held", ModerationState.AUTO_HELD.wireName)
        assertEquals("annual_window", BlackoutRecurrence.ANNUAL_WINDOW.wireName)
    }

    @Test
    fun malformed_values_are_refused_at_construction() {
        assertFailsWith<IllegalArgumentException> { PersonId("") }
        assertFailsWith<IllegalArgumentException> { CalendarDate(2026, 13, 1) }
        assertFailsWith<IllegalArgumentException> { TimeOfDay(24, 0) }
        assertFailsWith<IllegalArgumentException> { SurfacingWeight(false, ItemType.NOTE, -1) }
    }

    @Test
    fun civil_date_maths_is_exact_across_leap_years_and_centuries() {
        for (iso in listOf("2000-02-29", "1900-03-01", "2024-02-29", "2026-12-31", "1970-01-01")) {
            assertEquals(iso, CalendarDate.parse(iso).toIso8601())
        }
    }
}
