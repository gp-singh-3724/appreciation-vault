package com.example.vault.shared.platform

import com.example.vault.shared.model.OpaqueId
import com.example.vault.shared.model.Timestamp

/**
 * Structured logging, with no way to write a message body.
 *
 * `TECH.md` §6: *"No message content in logs. Ever. Scrub at the logger, from the first commit.
 * Impossible to retrofit, because by then the leaks are already written to disk."*
 *
 * A scrubber that inspects strings is the usual answer and it is the wrong one — it runs after
 * the call site has already decided to pass content, and it fails open on anything it does not
 * recognise. So this logger has **no free-text parameter anywhere**:
 *
 * - the event is a [LogEvent] — a closed enum, not a string;
 * - the field name is a [LogKey] — a closed enum, not a string;
 * - the field *value* may only be a number, a boolean, an enum constant, a [Timestamp] or an
 *   [OpaqueId]. There is deliberately no `String` overload on [LogFieldsBuilder].
 *
 * The result is that leaking `item.body.whatHappened` into a log line is not something the
 * type checker will accept. That is the whole design.
 */
interface Log {
    fun log(level: LogLevel, event: LogEvent, fields: LogFields)
}

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/**
 * Every log line this module can emit. Adding a case is a deliberate act; there is no escape
 * hatch that takes a string.
 */
enum class LogEvent {
    // ── sync ──
    SYNC_PULL_STARTED,
    SYNC_PAGE_APPLIED,
    SYNC_PULL_COMPLETED,
    SYNC_CURSOR_REJECTED,
    SYNC_EPOCH_CHANGED,
    SYNC_FULL_RESYNC_REQUIRED,
    SYNC_PAGE_APPLY_FAILED,
    SYNC_PUSH_STARTED,
    SYNC_PUSH_ACCEPTED,
    SYNC_PUSH_REJECTED,
    SYNC_TOMBSTONE_APPLIED,

    // ── surfacing ──
    SURFACING_SERVED,
    SURFACING_SUPPRESSED,
    SURFACING_NO_CANDIDATES,

    // ── media ──
    MEDIA_PREFETCH_STARTED,
    MEDIA_PREFETCH_COMPLETED,
    MEDIA_PREFETCH_FAILED,

    // ── vault adoption: a device-local vault re-parented onto the one the server issued ──
    VAULT_ADOPTED,
    VAULT_ADOPTION_FAILED,
}

/** Every field name this module can attach to a log line. */
enum class LogKey {
    VAULT_ID,
    ITEM_ID,
    PERSON_ID,
    COLLECTION_ID,
    MEDIA_ID,
    RULE_ID,
    PROMPT_ID,
    CLIENT_EVENT_ID,

    CHANNEL,
    REASON,
    ENTITY,
    FIELD,
    OUTCOME,

    EPOCH,
    ROW_COUNT,
    TOMBSTONE_COUNT,
    PAGE_INDEX,
    PAGE_SIZE,
    ATTEMPT,
    DURATION_MS,
    BYTE_SIZE,
    HTTP_STATUS,
    CANDIDATE_COUNT,
    ELIGIBLE_COUNT,

    AT,
    HAS_MORE,
    FULL_RESYNC,
}

/** An immutable set of structured fields. Nothing in here can be message content. */
class LogFields internal constructor(internal val entries: List<Pair<LogKey, String>>) {

    /** `key=value key=value`, stable order, for a platform sink that only takes a line. */
    fun render(): String = entries.joinToString(" ") { (k, v) -> "${k.name.lowercase()}=$v" }

    companion object {
        val EMPTY: LogFields = LogFields(emptyList())
    }
}

/**
 * The only way to build [LogFields]. Note what is missing: an overload taking [String].
 * Restoring one would undo §6, so it must not be added — pass an [OpaqueId] or an enum instead.
 */
class LogFieldsBuilder internal constructor() {
    private val entries = mutableListOf<Pair<LogKey, String>>()

    fun put(key: LogKey, value: Long): LogFieldsBuilder = apply { entries += key to value.toString() }

    fun put(key: LogKey, value: Int): LogFieldsBuilder = apply { entries += key to value.toString() }

    fun put(key: LogKey, value: Boolean): LogFieldsBuilder = apply { entries += key to value.toString() }

    /** Identifiers are opaque and safe: they name a row, they do not describe it. */
    fun put(key: LogKey, value: OpaqueId): LogFieldsBuilder = apply { entries += key to value.value }

    /** Enum constants are a closed vocabulary chosen by us, never by a user. */
    fun put(key: LogKey, value: Enum<*>): LogFieldsBuilder = apply { entries += key to value.name.lowercase() }

    fun put(key: LogKey, value: Timestamp): LogFieldsBuilder = apply { entries += key to value.toIso8601() }

    internal fun build(): LogFields = LogFields(entries.toList())
}

fun logFields(build: LogFieldsBuilder.() -> Unit): LogFields =
    LogFieldsBuilder().apply(build).build()

fun Log.debug(event: LogEvent, fields: LogFields = LogFields.EMPTY) = log(LogLevel.DEBUG, event, fields)
fun Log.info(event: LogEvent, fields: LogFields = LogFields.EMPTY) = log(LogLevel.INFO, event, fields)
fun Log.warn(event: LogEvent, fields: LogFields = LogFields.EMPTY) = log(LogLevel.WARN, event, fields)
fun Log.error(event: LogEvent, fields: LogFields = LogFields.EMPTY) = log(LogLevel.ERROR, event, fields)

/** Drops everything. The default wherever a [Log] is optional, so no call site has to null-check. */
object NoopLog : Log {
    override fun log(level: LogLevel, event: LogEvent, fields: LogFields) = Unit
}

expect fun systemLog(): Log
