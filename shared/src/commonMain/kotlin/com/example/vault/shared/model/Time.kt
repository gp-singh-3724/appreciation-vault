package com.example.vault.shared.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * An instant, as milliseconds since the Unix epoch.
 *
 * This is our own type on purpose. No `kotlinx.datetime` or `kotlin.time` type appears in any
 * public signature in this module, because at Stage 2 the whole surface is exported to an
 * Objective-C framework and third-party value types do not survive that crossing
 * (`TECH.md` §4).
 *
 * Serialises as an ISO-8601 UTC string, so a payload is readable in a log of *structure* and
 * matches what Postgres `timestamptz` emits.
 */
@Serializable(with = TimestampSerializer::class)
data class Timestamp(val epochMillis: Long) : Comparable<Timestamp> {

    override fun compareTo(other: Timestamp): Int = epochMillis.compareTo(other.epochMillis)

    fun plusMillis(millis: Long): Timestamp = Timestamp(epochMillis + millis)

    fun plusHours(hours: Long): Timestamp = plusMillis(hours * 3_600_000L)

    fun plusDays(days: Long): Timestamp = plusMillis(days * 86_400_000L)

    /** Whole hours from this instant to [other]; negative if [other] is earlier. */
    fun hoursUntil(other: Timestamp): Long = (other.epochMillis - epochMillis) / 3_600_000L

    fun toIso8601(): String = Iso8601.formatInstant(epochMillis)

    override fun toString(): String = toIso8601()

    companion object {
        val EPOCH: Timestamp = Timestamp(0L)

        fun parse(iso8601: String): Timestamp = Timestamp(Iso8601.parseInstant(iso8601))
    }
}

/**
 * A civil date with no timezone: `event_date`, `reveal_local_date`, a blackout day.
 *
 * `FEATURES.md` §3.1 — a reveal is stored as intent, never as an instant, because tzdata changes
 * and an instant frozen months earlier then fires on the wrong local day.
 */
@Serializable(with = CalendarDateSerializer::class)
data class CalendarDate(val year: Int, val month: Int, val day: Int) : Comparable<CalendarDate> {

    init {
        require(month in 1..12) { "month out of range" }
        require(day in 1..31) { "day out of range" }
    }

    /** Month and day only, as `month * 100 + day`. The comparison key for an annual recurrence. */
    val monthDay: Int get() = month * 100 + day

    private val ordinal: Int get() = year * 10_000 + monthDay

    override fun compareTo(other: CalendarDate): Int = ordinal.compareTo(other.ordinal)

    fun toIso8601(): String = Iso8601.formatDate(year, month, day)

    override fun toString(): String = toIso8601()

    companion object {
        fun parse(iso8601: String): CalendarDate {
            val packed = Iso8601.parseDate(iso8601)
            return CalendarDate(packed / 10_000, (packed / 100) % 100, packed % 100)
        }
    }
}

/** A wall-clock time of day with no date and no zone: quiet-hours bounds, `reveal_local_time`. */
@Serializable(with = TimeOfDaySerializer::class)
data class TimeOfDay(val hour: Int, val minute: Int) : Comparable<TimeOfDay> {

    init {
        require(hour in 0..23) { "hour out of range" }
        require(minute in 0..59) { "minute out of range" }
    }

    val minuteOfDay: Int get() = hour * 60 + minute

    override fun compareTo(other: TimeOfDay): Int = minuteOfDay.compareTo(other.minuteOfDay)

    fun toIso8601(): String = Iso8601.formatTime(hour, minute)

    override fun toString(): String = toIso8601()

    companion object {
        val MIDNIGHT: TimeOfDay = TimeOfDay(0, 0)

        fun parse(text: String): TimeOfDay {
            val packed = Iso8601.parseTime(text)
            return TimeOfDay(packed / 60, packed % 60)
        }
    }
}

/**
 * An IANA timezone identifier, e.g. `Asia/Kolkata`.
 *
 * Required on [Person]: a reveal that fires on the wrong local day is unrecoverable
 * (`TECH.md` §3.1).
 */
@Serializable(with = TimeZoneIdSerializer::class)
data class TimeZoneId(val value: String) {
    init { require(value.isNotBlank()) { "timezone id must not be blank" } }

    override fun toString(): String = value

    companion object {
        val UTC: TimeZoneId = TimeZoneId("UTC")
    }
}

/** A BCP-47 language tag: `en`, `hi`, `pa`, `ta`. */
@Serializable(with = LanguageTagSerializer::class)
data class LanguageTag(val value: String) {
    init { require(value.isNotBlank()) { "language tag must not be blank" } }

    override fun toString(): String = value

    companion object {
        val EN: LanguageTag = LanguageTag("en")
    }
}

// ---------------------------------------------------------------------------------------------
// Serializers. Each of these renders as a bare JSON string, never as an object, so the wire
// contract does not leak the Kotlin wrapper.
// ---------------------------------------------------------------------------------------------

internal abstract class StringFormSerializer<T : Any>(
    name: String,
    private val unwrap: (T) -> String,
    private val wrap: (String) -> T,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(unwrap(value))
    override fun deserialize(decoder: Decoder): T = wrap(decoder.decodeString())
}

internal object TimestampSerializer :
    StringFormSerializer<Timestamp>("Timestamp", Timestamp::toIso8601, Timestamp::parse)

internal object CalendarDateSerializer :
    StringFormSerializer<CalendarDate>("CalendarDate", CalendarDate::toIso8601, CalendarDate::parse)

internal object TimeOfDaySerializer :
    StringFormSerializer<TimeOfDay>("TimeOfDay", TimeOfDay::toIso8601, TimeOfDay::parse)

internal object TimeZoneIdSerializer :
    StringFormSerializer<TimeZoneId>("TimeZoneId", TimeZoneId::value, ::TimeZoneId)

internal object LanguageTagSerializer :
    StringFormSerializer<LanguageTag>("LanguageTag", LanguageTag::value, ::LanguageTag)
