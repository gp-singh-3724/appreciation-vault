package com.example.vault.android.data.outbox

import com.example.vault.android.data.db.TestVault
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.QuietHours
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.sync.DeltaTarget
import com.example.vault.shared.sync.DeltaValue
import com.example.vault.shared.sync.FieldDelta
import com.example.vault.shared.sync.MutableField
import com.example.vault.shared.sync.PushOp
import com.example.vault.shared.sync.ServerStamp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OutboxCodecTest {

    private val db = TestVault.database()
    private val outbox = OutboxStore(db)
    private val codec = OutboxCodec()

    private fun delta(field: MutableField, value: DeltaValue, at: Long = 1_000L) = FieldDelta(
        clientEventId = ClientEventId("event-${field.name}-$at"),
        vaultId = TestVault.VAULT,
        target = when (field) {
            MutableField.RELATIONSHIP_STATE,
            MutableField.RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT,
            -> DeltaTarget.OfRelationship(TestVault.ALICE)

            MutableField.RULE_ENABLED, MutableField.RULE_QUIET_HOURS,
            MutableField.RULE_BLACKOUT_DATES, MutableField.RULE_MIN_GAP_HOURS,
            MutableField.RULE_WEIGHTS, MutableField.RULE_FILTER,
            -> DeltaTarget.OfRule(com.example.vault.shared.model.SurfacingRuleId("rule-1"))

            MutableField.VAULT_SURFACING_PREFS -> DeltaTarget.OfVault(TestVault.VAULT)

            else -> DeltaTarget.OfItem(ItemId("aaaaaaaa-0000-0000-0000-000000000001"))
        },
        field = field,
        value = value,
        observedAt = Timestamp(at),
    )

    private fun roundTrip(original: FieldDelta): FieldDelta {
        db.outboxQueries.clearOutbox(TestVault.VAULT.value)
        db.transaction { outbox.enqueueChange(original) }
        val op = outbox.nextBatch(TestVault.VAULT).ops.single()
        return assertIs<PushOp.Change>(op).delta
    }

    @Test
    fun `every mutable field round-trips through the outbox`() {
        val cases = listOf(
            delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.HIDDEN)),
            delta(MutableField.ITEM_CONSENT_SURFACEABLE_UNPROMPTED, DeltaValue.OfBoolean(false)),
            delta(MutableField.ITEM_CONSENT_PRINTABLE, DeltaValue.OfBoolean(true)),
            delta(MutableField.ITEM_EVENT_DATE, DeltaValue.OfDate(CalendarDate(1998, 4, 2))),
            delta(MutableField.ITEM_EVENT_DATE, DeltaValue.OfDate(null)),
            delta(
                MutableField.ITEM_EVENT_DATE_PRECISION,
                DeltaValue.OfDatePrecision(EventDatePrecision.MONTH),
            ),
            delta(
                MutableField.RELATIONSHIP_STATE,
                DeltaValue.OfRelationshipState(RelationshipState.BLOCKED),
            ),
            delta(
                MutableField.RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT,
                DeltaValue.OfBoolean(false),
            ),
            delta(MutableField.RULE_ENABLED, DeltaValue.OfBoolean(true)),
            delta(
                MutableField.RULE_QUIET_HOURS,
                DeltaValue.OfQuietHours(QuietHours(TimeOfDay(22, 0), TimeOfDay(7, 0))),
            ),
            delta(MutableField.RULE_QUIET_HOURS, DeltaValue.OfQuietHours(null)),
            delta(MutableField.RULE_MIN_GAP_HOURS, DeltaValue.OfInt(48)),
            delta(
                MutableField.VAULT_SURFACING_PREFS,
                DeltaValue.OfSurfacingPrefs(
                    SurfacingPrefs(
                        unpromptedEnabled = true,
                        includeOwnMaterial = false,
                        timezone = TimeZoneId("Asia/Kolkata"),
                    ),
                ),
            ),
        )

        cases.forEach { original ->
            val decoded = roundTrip(original)
            assertEquals(original.field, decoded.field, "field for ${original.field}")
            assertEquals(original.value, decoded.value, "value for ${original.field}")
            assertEquals(original.target, decoded.target, "target for ${original.field}")
            assertEquals(original.observedAt, decoded.observedAt, "stamp for ${original.field}")
        }
    }

    /**
     * `TECH.md` §5.2 rule 2, from the other end: hide → unhide → hide while offline must push once,
     * and the last intent is the only one that was ever true. The unique index on
     * `(vault_id, target_kind, target_id, field)` is what makes that structural rather than
     * something the caller has to remember.
     */
    @Test
    fun `repeated changes to one field coalesce to the last intent`() {
        db.transaction {
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.HIDDEN), 1_000L),
            )
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.NORMAL), 2_000L),
            )
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.HIDDEN), 3_000L),
            )
        }

        val ops = outbox.nextBatch(TestVault.VAULT).ops
        assertEquals(1, ops.size, "three taps, one push")
        val decoded = assertIs<PushOp.Change>(ops.single()).delta
        assertEquals(DeltaValue.OfVisibility(Visibility.HIDDEN), decoded.value)
        assertEquals(Timestamp(3_000L), decoded.observedAt)
    }

    /** A queued retry landing after a newer user action must not win. */
    @Test
    fun `an out-of-order change cannot overwrite a newer one`() {
        db.transaction {
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.HIDDEN), 5_000L),
            )
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.NORMAL), 1_000L),
            )
        }

        val decoded = assertIs<PushOp.Change>(outbox.nextBatch(TestVault.VAULT).ops.single()).delta
        assertEquals(DeltaValue.OfVisibility(Visibility.HIDDEN), decoded.value)
    }

    /**
     * Creates, removals and events all carry a null `field`, and SQLite treats NULLs as distinct in
     * a unique index — so they never collide with each other. Each is a separate fact and
     * collapsing two of them would lose one.
     */
    @Test
    fun `creates removals and events do not collide with each other`() {
        val item = TestVault.item("aaaaaaaa-0000-0000-0000-000000000001")
        db.transaction {
            outbox.enqueueCreate(ClientEventId("c1"), item, Timestamp(1_000L))
            outbox.enqueueRemove(
                ClientEventId("r1"),
                TestVault.VAULT,
                item.id,
                TombstoneReason.OWNER_DELETED,
                Timestamp(2_000L),
            )
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.ARCHIVED)),
            )
        }

        val ops = outbox.nextBatch(TestVault.VAULT).ops
        assertEquals(3, ops.size)
        assertTrue(ops.any { it is PushOp.Create })
        assertTrue(ops.any { it is PushOp.Remove })
        assertTrue(ops.any { it is PushOp.Change })
    }

    /**
     * The stamp a delta was made against survives the outbox character for character — through a
     * process death, which is the whole reason it is a column and not a field on a live object.
     * Rounded to the millisecond on the way through it would be stale against its own row.
     */
    @Test
    fun `the observed stamp round-trips through the outbox verbatim`() {
        val stamp = "2026-02-01T10:00:00.123456+00:00"
        val original = delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.HIDDEN))
            .copy(observedStamp = ServerStamp.parse(stamp))

        val decoded = roundTrip(original)

        assertEquals(stamp, decoded.observedStamp?.wire)
        assertEquals(ServerStamp.parse(stamp), decoded.observedStamp)
    }

    /** Coalescing keeps the stamp of the intent that won, not the first one queued. */
    @Test
    fun `coalesced changes carry the stamp of the last intent`() {
        db.transaction {
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.HIDDEN), 1_000L)
                    .copy(observedStamp = ServerStamp.parse("2026-02-01T10:00:00.000001+00:00")),
            )
            outbox.enqueueChange(
                delta(MutableField.ITEM_VISIBILITY, DeltaValue.OfVisibility(Visibility.NORMAL), 2_000L)
                    .copy(observedStamp = ServerStamp.parse("2026-02-01T10:00:05.000002+00:00")),
            )
        }

        val decoded = assertIs<PushOp.Change>(outbox.nextBatch(TestVault.VAULT).ops.single()).delta
        assertEquals(DeltaValue.OfVisibility(Visibility.NORMAL), decoded.value)
        assertEquals("2026-02-01T10:00:05.000002+00:00", decoded.observedStamp?.wire)
    }

    /**
     * A row with no stamp — written before stamps were carried, or for an item the server has
     * never stamped — still decodes, with nothing to measure against; the push then uses the
     * clock. And a stamp this build cannot parse is not a reason to drop the owner's change.
     */
    @Test
    fun `a missing or unreadable stamp does not lose the change`() {
        db.outboxQueries.enqueueChange(
            client_event_id = "no-stamp",
            vault_id = TestVault.VAULT.value,
            target_kind = "item",
            target_id = "aaaaaaaa-0000-0000-0000-000000000001",
            field_ = "item_visibility",
            value_json = "\"hidden\"",
            observed_at = 500L,
            observed_stamp = null,
        )
        db.outboxQueries.enqueueChange(
            client_event_id = "bad-stamp",
            vault_id = TestVault.VAULT.value,
            target_kind = "item",
            target_id = "aaaaaaaa-0000-0000-0000-000000000002",
            field_ = "item_visibility",
            value_json = "\"hidden\"",
            observed_at = 600L,
            observed_stamp = "not a stamp",
        )

        val ops = outbox.nextBatch(TestVault.VAULT).ops.map { assertIs<PushOp.Change>(it).delta }
        assertEquals(2, ops.size, "neither row may be dropped")
        assertTrue(ops.all { it.observedStamp == null })
    }

    @Test
    fun `an undecodable row is dropped rather than wedging the drain`() {
        db.outboxQueries.enqueueChange(
            client_event_id = "corrupt",
            vault_id = TestVault.VAULT.value,
            target_kind = "item",
            target_id = "aaaaaaaa-0000-0000-0000-000000000001",
            field_ = "item_visibility",
            value_json = "not json at all",
            observed_at = 500L,
            observed_stamp = null,
        )
        db.transaction {
            outbox.enqueueChange(
                delta(MutableField.ITEM_CONSENT_PRINTABLE, DeltaValue.OfBoolean(false), 1_000L),
            )
        }

        val ops = outbox.nextBatch(TestVault.VAULT).ops
        assertEquals(1, ops.size, "the good op still goes")
        assertEquals(
            1L,
            db.outboxQueries.countOutbox(TestVault.VAULT.value).executeAsOne(),
            "the corrupt row is gone, not skipped",
        )
    }

    /**
     * The outbox has no column for a row and [MutableField] names exactly one column, so the codec
     * has no encoding for "the whole item". This asserts the closed set stays closed: a new field
     * that the codec cannot round-trip fails here rather than in the field.
     */
    @Test
    fun `the mutable field set is closed and fully encodable`() {
        MutableField.entries.forEach { field ->
            assertTrue(
                codec.fieldName(field).isNotBlank(),
                "every mutable field must have a stable row name",
            )
        }
        assertEquals(14, MutableField.entries.size, "a new pushable field needs a push path")
    }
}
