package com.example.vault.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A weight on `(authored_by_owner, type)` — not on type alone.
 *
 * `FEATURES.md` §3.1: a friend's `note` and the owner's note to self are the same type and must
 * not weigh the same. `weight_by_type` cannot express §1.1's own goal, so the key is the pair.
 */
@Serializable
data class SurfacingWeight(
    @SerialName("authored_by_owner") val authoredByOwner: Boolean,
    @SerialName("type") val type: ItemType,
    @SerialName("weight") val weight: Int,
) {
    init { require(weight >= 0) { "weight must not be negative" } }
}

/**
 * Quiet hours in the owner's local wall clock. May wrap midnight — `22:00`–`07:00` is the
 * expected shape and is the case that a naive `start <= t && t < end` gets wrong.
 */
@Serializable
data class QuietHours(
    @SerialName("start") val start: TimeOfDay,
    @SerialName("end") val end: TimeOfDay,
) {
    /** True when [local] falls inside the window, handling the midnight wrap. */
    fun contains(local: TimeOfDay): Boolean {
        val t = local.minuteOfDay
        val s = start.minuteOfDay
        val e = end.minuteOfDay
        return if (s <= e) t >= s && t < e else t >= s || t < e
    }
}

/**
 * A date nothing is surfaced on, with recurrence.
 *
 * A flat date list protects the first anniversary and then fails on precisely the day the
 * feature exists for (`FEATURES.md` §3.1). [recurrence] is what stops that.
 *
 * - [BlackoutRecurrence.ANNUAL] — month/day of [start], every year. [end] ignored.
 * - [BlackoutRecurrence.ONCE] — the dated span [start]..[end] inclusive, this year only.
 * - [BlackoutRecurrence.ANNUAL_WINDOW] — month/day of [start] to month/day of [end], every year,
 *   wrapping the year boundary if [end] is earlier in the calendar than [start].
 */
@Serializable
data class BlackoutDate(
    @SerialName("recurrence") val recurrence: BlackoutRecurrence,
    @SerialName("start") val start: CalendarDate,
    @SerialName("end") val end: CalendarDate? = null,
) {
    /** True when [date], a local civil date, falls inside this blackout. */
    fun covers(date: CalendarDate): Boolean = when (recurrence) {
        BlackoutRecurrence.ANNUAL -> date.monthDay == start.monthDay

        BlackoutRecurrence.ONCE -> {
            val last = end ?: start
            date >= start && date <= last
        }

        BlackoutRecurrence.ANNUAL_WINDOW -> {
            val last = end ?: start
            val d = date.monthDay
            val s = start.monthDay
            val e = last.monthDay
            if (s <= e) d in s..e else d >= s || d <= e
        }
    }
}

/** Which items a rule will even consider. Everything here is an intersection. */
@Serializable
data class SurfacingFilter(
    /** Empty means "no restriction", not "nothing". */
    @SerialName("types") val types: Set<ItemType> = emptySet(),
    @SerialName("people") val people: Set<PersonId> = emptySet(),
    @SerialName("date_ranges") val dateRanges: List<DateRange> = emptyList(),
) {
    companion object {
        val NONE: SurfacingFilter = SurfacingFilter()
    }
}

/** An inclusive civil-date span, matched against `Item.event_date`. */
@Serializable
data class DateRange(
    @SerialName("start") val start: CalendarDate,
    @SerialName("end") val end: CalendarDate,
) {
    fun contains(date: CalendarDate): Boolean = date >= start && date <= end
}

/**
 * One channel's policy. `FEATURES.md` §2, P2 — surfacing is a layer, not a feature, and this is
 * the whole of that layer's configuration. "Mental health mode" at Stage 3 is a different set of
 * these rows, not a different app.
 *
 * Everything is opt-in and user-configured. There is no mood detection here, at any stage
 * (`FEATURES.md` §4.4).
 */
@Serializable
data class SurfacingRule(
    @SerialName("id") val id: SurfacingRuleId,
    @SerialName("vault_id") val vaultId: VaultId,
    @SerialName("channel") val channel: SurfacingChannel,
    @SerialName("enabled") val enabled: Boolean = false,

    @SerialName("filter") val filter: SurfacingFilter = SurfacingFilter.NONE,
    @SerialName("weights") val weights: List<SurfacingWeight> = DEFAULT_WEIGHTS,

    @SerialName("quiet_hours") val quietHours: QuietHours? = null,
    @SerialName("blackout_dates") val blackoutDates: List<BlackoutDate> = emptyList(),

    /**
     * Rotation. An item that was surfaced less than this many hours ago is not eligible again,
     * which is what stops the same three messages cycling forever.
     */
    @SerialName("min_gap_hours") val minGapHours: Int = 72,

    @SerialName("updated_at") val updatedAt: Timestamp = Timestamp.EPOCH,
) {
    init { require(minGapHours >= 0) { "min_gap_hours must not be negative" } }

    /** The configured weight for the pair, or the default for that pair if unconfigured. */
    fun weightFor(authoredByOwner: Boolean, type: ItemType): Int =
        weights.firstOrNull { it.authoredByOwner == authoredByOwner && it.type == type }?.weight
            ?: defaultWeightFor(authoredByOwner, type)

    companion object {
        /**
         * Defaults. Others' appreciation is the heaviest thing in the vault; the owner's own
         * material is present but light, because it is only ever reached when there is nothing
         * from anyone else (see the tiering in `SurfacingEngine`).
         */
        val DEFAULT_WEIGHTS: List<SurfacingWeight> = buildList {
            add(SurfacingWeight(false, ItemType.APPRECIATION, 100))
            add(SurfacingWeight(false, ItemType.AUDIO, 90))
            add(SurfacingWeight(false, ItemType.VIDEO, 80))
            add(SurfacingWeight(false, ItemType.SAVED_MESSAGE, 60))
            add(SurfacingWeight(false, ItemType.NOTE, 50))
            add(SurfacingWeight(false, ItemType.PHOTO, 30))
            add(SurfacingWeight(false, ItemType.MILESTONE, 20))
            add(SurfacingWeight(true, ItemType.APPRECIATION, 20))
            add(SurfacingWeight(true, ItemType.SAVED_MESSAGE, 18))
            add(SurfacingWeight(true, ItemType.AUDIO, 12))
            add(SurfacingWeight(true, ItemType.VIDEO, 10))
            add(SurfacingWeight(true, ItemType.NOTE, 10))
            add(SurfacingWeight(true, ItemType.PHOTO, 8))
            add(SurfacingWeight(true, ItemType.MILESTONE, 5))
        }

        private fun defaultWeightFor(authoredByOwner: Boolean, type: ItemType): Int =
            DEFAULT_WEIGHTS.firstOrNull {
                it.authoredByOwner == authoredByOwner && it.type == type
            }?.weight ?: 1
    }
}

/**
 * What was shown, when, through which channel, and what the owner did next.
 *
 * **`itemId` only — never any message content, not even here** (`FEATURES.md` §3). There is no
 * field on this type that could hold a body, and that is the point.
 *
 * Written offline, so pushes must be replay-safe: [clientEventId] is the idempotency key.
 */
@Serializable
data class SurfacingEvent(
    @SerialName("client_event_id") val clientEventId: ClientEventId,
    @SerialName("vault_id") val vaultId: VaultId,
    @SerialName("item_id") val itemId: ItemId,
    @SerialName("channel") val channel: SurfacingChannel,
    @SerialName("shown_at") val shownAt: Timestamp,
    @SerialName("outcome") val outcome: SurfacingOutcome,
)
