package com.example.vault.shared.model

/**
 * Hand-rolled ISO-8601 for the two wire shapes this product exchanges: an instant in UTC and a
 * civil date.
 *
 * Deliberately dependency-free. Every timestamp in the sync cursor and in every wire payload
 * goes through here, so the format must not shift underneath us when a datetime library changes
 * its `toString()`. Civil-calendar maths is Howard Hinnant's `days_from_civil` /
 * `civil_from_days`, which is exact for the whole proleptic Gregorian range.
 *
 * Timezone-aware maths (quiet hours, blackout dates) is a different problem and needs real
 * tzdata; it lives in [com.example.vault.shared.surfacing.LocalCalendar].
 */
internal object Iso8601 {

    private const val MILLIS_PER_DAY = 86_400_000L
    private const val NANOS_PER_MILLI = 1_000_000

    fun formatInstant(epochMillis: Long): String {
        val days = epochMillis.floorDiv(MILLIS_PER_DAY)
        val msOfDay = epochMillis.mod(MILLIS_PER_DAY)
        val (y, m, d) = civilFromDays(days)
        val hour = (msOfDay / 3_600_000L).toInt()
        val minute = ((msOfDay / 60_000L) % 60L).toInt()
        val second = ((msOfDay / 1_000L) % 60L).toInt()
        val milli = (msOfDay % 1_000L).toInt()
        return buildString(24) {
            append(pad4(y)); append('-'); append(pad2(m)); append('-'); append(pad2(d))
            append('T')
            append(pad2(hour)); append(':'); append(pad2(minute)); append(':'); append(pad2(second))
            append('.'); append(pad3(milli))
            append('Z')
        }
    }

    /**
     * An instant the way the wire carries it: whole milliseconds since the epoch, plus the
     * nanoseconds *within* that millisecond that [Timestamp] cannot hold.
     *
     * Postgres stamps are microseconds and the sync cursor is ordered by them (`TECH.md` §5.1);
     * a reveal restamps every approved item one microsecond apart, so hundreds of rows share a
     * millisecond. Anything that orders or resumes the stream must see the whole fraction.
     */
    data class InstantParts(val epochMillis: Long, val nanosOfMilli: Int) {
        init { require(nanosOfMilli in 0 until NANOS_PER_MILLI) { "nanos out of range" } }
    }

    /**
     * Accepts `2026-09-08T10:00:00Z`, `…10:00:00.123456+00:00`, `…+05:30` and a bare
     * `2026-09-08T10:00:00` (treated as UTC). PostgREST emits microsecond precision with a
     * numeric offset, so both of those must parse.
     *
     * Truncates towards the millisecond. Only the parts of the model that live at millisecond
     * precision should call this; the cursor goes through [parseInstantParts].
     */
    fun parseInstant(text: String): Long = parseInstantParts(text).epochMillis

    /** The full-precision form of [parseInstant]. Fractions beyond nine digits are truncated. */
    fun parseInstantParts(text: String): InstantParts {
        val s = text.trim()
        require(s.length >= 19) { "not an ISO-8601 instant" }
        require(s[4] == '-' && s[7] == '-') { "not an ISO-8601 instant" }
        val year = s.substring(0, 4).toInt()
        val month = s.substring(5, 7).toInt()
        val day = s.substring(8, 10).toInt()
        require(s[10] == 'T' || s[10] == 't' || s[10] == ' ') { "missing date/time separator" }
        val hour = s.substring(11, 13).toInt()
        val minute = s.substring(14, 16).toInt()
        val second = s.substring(17, 19).toInt()

        var i = 19
        var millis = 0
        var nanosOfMilli = 0
        if (i < s.length && s[i] == '.') {
            i++
            val start = i
            while (i < s.length && s[i].isDigit()) i++
            val frac = s.substring(start, i)
            require(frac.isNotEmpty()) { "empty fractional second" }
            // Pad to nine digits: the first three are the millisecond, the next six the
            // nanoseconds within it. Postgres never emits more than six in total.
            val nineDigits = (frac + "000000000").substring(0, 9)
            millis = nineDigits.substring(0, 3).toInt()
            nanosOfMilli = nineDigits.substring(3, 9).toInt()
        }

        var offsetMinutes = 0
        if (i < s.length) {
            when (s[i]) {
                'Z', 'z' -> i++
                '+', '-' -> {
                    val sign = if (s[i] == '-') -1 else 1
                    val oh = s.substring(i + 1, i + 3).toInt()
                    // "+0530" and "+05:30" are both legal.
                    val om = when {
                        i + 6 <= s.length && s[i + 3] == ':' -> s.substring(i + 4, i + 6).toInt()
                        i + 5 <= s.length -> s.substring(i + 3, i + 5).toInt()
                        else -> 0
                    }
                    offsetMinutes = sign * (oh * 60 + om)
                    i = s.length
                }
                else -> throw IllegalArgumentException("unexpected trailing text in instant")
            }
        }

        val days = daysFromCivil(year, month, day)
        val utcMillis = days * MILLIS_PER_DAY +
            hour * 3_600_000L + minute * 60_000L + second * 1_000L + millis
        return InstantParts(utcMillis - offsetMinutes * 60_000L, nanosOfMilli)
    }

    /**
     * A fixed-width UTC rendering with nine fractional digits, e.g.
     * `2026-09-08T10:00:00.123456000Z`.
     *
     * Every instant renders to the same width, so **lexical order is instant order** — which is
     * what lets the sync layer order rows by the server's stamp without a type that holds
     * sub-millisecond precision. Exact for any Postgres stamp (six digits) with room to spare.
     * Not sent anywhere: the wire carries the server's own string back verbatim.
     */
    fun canonicalInstant(parts: InstantParts): String =
        formatInstant(parts.epochMillis).dropLast(1) + pad6(parts.nanosOfMilli) + "Z"

    fun canonicalInstant(text: String): String = canonicalInstant(parseInstantParts(text))

    fun formatDate(year: Int, month: Int, day: Int): String =
        pad4(year) + "-" + pad2(month) + "-" + pad2(day)

    /** Returns `year * 10000 + month * 100 + day` packed, so the caller can build its own type. */
    fun parseDate(text: String): Int {
        val s = text.trim()
        require(s.length == 10 && s[4] == '-' && s[7] == '-') { "not an ISO-8601 date" }
        return s.substring(0, 4).toInt() * 10_000 +
            s.substring(5, 7).toInt() * 100 +
            s.substring(8, 10).toInt()
    }

    fun formatTime(hour: Int, minute: Int): String = pad2(hour) + ":" + pad2(minute)

    /** Returns `hour * 60 + minute`. */
    fun parseTime(text: String): Int {
        val s = text.trim()
        require(s.length >= 5 && s[2] == ':') { "not an ISO-8601 local time" }
        return s.substring(0, 2).toInt() * 60 + s.substring(3, 5).toInt()
    }

    /** Days since 1970-01-01 for a proleptic Gregorian civil date. */
    fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400                                   // [0, 399]
        val mp = if (month > 2) month - 3 else month + 9          // [0, 11]
        val doy = (153L * mp + 2) / 5 + day - 1                   // [0, 365]
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy           // [0, 146096]
        return era * 146_097 + doe - 719_468
    }

    /** Inverse of [daysFromCivil]. Returns (year, month, day). */
    fun civilFromDays(daysSinceEpoch: Long): Triple<Int, Int, Int> {
        val z = daysSinceEpoch + 719_468
        val era = (if (z >= 0) z else z - 146_096) / 146_097
        val doe = z - era * 146_097                               // [0, 146096]
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)          // [0, 365]
        val mp = (5 * doy + 2) / 153                               // [0, 11]
        val d = doy - (153 * mp + 2) / 5 + 1                       // [1, 31]
        val m = if (mp < 10) mp + 3 else mp - 9                    // [1, 12]
        return Triple((if (m <= 2) y + 1 else y).toInt(), m.toInt(), d.toInt())
    }

    private fun pad2(v: Int): String = if (v < 10) "0$v" else v.toString()
    private fun pad3(v: Int): String = when {
        v < 10 -> "00$v"
        v < 100 -> "0$v"
        else -> v.toString()
    }

    private fun pad6(v: Int): String {
        val digits = v.toString()
        return "000000".substring(digits.length) + digits
    }

    private fun pad4(v: Int): String = when {
        v < 0 -> "-" + pad4(-v)
        v < 10 -> "000$v"
        v < 100 -> "00$v"
        v < 1000 -> "0$v"
        else -> v.toString()
    }
}
