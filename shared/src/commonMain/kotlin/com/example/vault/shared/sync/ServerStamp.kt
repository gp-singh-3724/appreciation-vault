package com.example.vault.shared.sync

import com.example.vault.shared.model.Iso8601
import com.example.vault.shared.model.Timestamp

/**
 * A server-issued `updated_at`, carried **verbatim**.
 *
 * Postgres allocates cursor stamps at microsecond precision under the vault row lock
 * (`TECH.md` §5.1), and a reveal restamps every approved item one microsecond apart — so two
 * hundred rows routinely share a millisecond. [Timestamp] holds milliseconds. Anything that
 * *orders* the stream or *resumes* it from a stamp must therefore never pass through
 * [Timestamp]: a cursor truncated to the millisecond and handed back as `.000` re-delivers the
 * whole group, and a client that then sees its own cursor come back unchanged concludes the stream
 * has stalled. That is the failure this type exists to make unexpressible.
 *
 * Two renderings are kept:
 *
 * - [wire] — the server's own string, character for character. It is what goes back to the
 *   server in `p_after_updated_at`, so the server compares its own value against itself and no
 *   rounding can happen on either side.
 * - [key] — a fixed-width canonical UTC rendering with nine fractional digits. Every instant
 *   renders to the same width, so **lexical order is instant order**, which is what lets the
 *   client merge per-entity streams in exactly the order the server would have.
 *
 * Equality and ordering are on [key]: `…Z` and `…+00:00` for the same instant are the same stamp.
 */
class ServerStamp private constructor(
    val wire: String,
    val key: String,
    private val epochMillis: Long,
) : Comparable<ServerStamp> {

    /** The millisecond view, for the parts of the model that live at that precision. Lossy. */
    fun toTimestamp(): Timestamp = Timestamp(epochMillis)

    override fun compareTo(other: ServerStamp): Int = key.compareTo(other.key)

    override fun equals(other: Any?): Boolean = other is ServerStamp && other.key == key

    override fun hashCode(): Int = key.hashCode()

    override fun toString(): String = wire

    companion object {
        /**
         * Parses any ISO-8601 instant PostgREST emits (`Z`, `+00:00`, `+05:30`, six fractional
         * digits) and keeps the text as given. Throws on anything that is not an instant, so a
         * malformed stamp surfaces at the wire boundary rather than as a wrong cursor.
         */
        fun parse(text: String): ServerStamp {
            val parts = Iso8601.parseInstantParts(text)
            return ServerStamp(text, Iso8601.canonicalInstant(parts), parts.epochMillis)
        }

        /**
         * A stamp at millisecond precision. For values the *client* holds — a test fixture, a
         * default — never for something the server sent: that goes through [parse] verbatim.
         */
        fun of(timestamp: Timestamp): ServerStamp = parse(timestamp.toIso8601())
    }
}
