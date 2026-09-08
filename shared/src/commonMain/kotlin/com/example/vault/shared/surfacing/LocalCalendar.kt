package com.example.vault.shared.surfacing

import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The one place in this module that needs real tzdata.
 *
 * Quiet hours and blackout dates are wall-clock concepts: 22:00 means 22:00 where the owner is,
 * and a death anniversary is a date on their calendar, not a UTC window. Getting that from a
 * fixed offset is wrong twice a year in every DST country and wrong permanently in India's
 * half-hour offset.
 *
 * `kotlinx-datetime` is confined to this file so the public surface stays in our own types —
 * nothing here appears in a signature outside the package (`TECH.md` §4).
 *
 * Still pure: it reads a timezone database, not a clock. The instant always arrives as a
 * parameter.
 */
internal object LocalCalendar {

    /** The owner's local civil date at [instant]. */
    fun dateAt(instant: Timestamp, zone: TimeZoneId): CalendarDate {
        val local = localDateTime(instant, zone)
        return CalendarDate(local.year, local.month.number, local.day)
    }

    /** The owner's local wall-clock time at [instant], to the minute. */
    fun timeAt(instant: Timestamp, zone: TimeZoneId): TimeOfDay {
        val local = localDateTime(instant, zone)
        return TimeOfDay(local.hour, local.minute)
    }

    private fun localDateTime(instant: Timestamp, zone: TimeZoneId) =
        Instant.fromEpochMilliseconds(instant.epochMillis)
            .toLocalDateTime(resolve(zone))

    /**
     * An unknown zone id must not take the whole surfacing pass down — a device with stale tzdata
     * would then simply stop showing anything. UTC is the conservative fallback: it can move a
     * quiet-hours boundary, it cannot crash the widget.
     */
    private fun resolve(zone: TimeZoneId): TimeZone =
        try {
            TimeZone.of(zone.value)
        } catch (_: Exception) {
            TimeZone.UTC
        }
}
