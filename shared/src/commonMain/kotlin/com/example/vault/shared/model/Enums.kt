package com.example.vault.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every enum here serialises as its snake_case wire name and stores as that same string in
 * SQLite, so a row read out of the local cache and a row read off the wire are the same text.
 */

@Serializable
enum class ItemType {
    @SerialName("appreciation") APPRECIATION,
    @SerialName("note") NOTE,
    @SerialName("photo") PHOTO,
    @SerialName("saved_message") SAVED_MESSAGE,
    @SerialName("audio") AUDIO,
    @SerialName("video") VIDEO,
    @SerialName("milestone") MILESTONE,
    ;

    val wireName: String
        get() = when (this) {
            APPRECIATION -> "appreciation"
            NOTE -> "note"
            PHOTO -> "photo"
            SAVED_MESSAGE -> "saved_message"
            AUDIO -> "audio"
            VIDEO -> "video"
            MILESTONE -> "milestone"
        }

    companion object {
        fun fromWireName(name: String): ItemType =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown item type")
    }
}

/** How the item arrived. Independent of who wrote it — see [Item.authoredByOwner]. */
@Serializable
enum class Provenance {
    @SerialName("collected") COLLECTED,
    @SerialName("direct") DIRECT,
    @SerialName("imported") IMPORTED,
    @SerialName("self") SELF,
    ;

    val wireName: String
        get() = when (this) {
            COLLECTED -> "collected"
            DIRECT -> "direct"
            IMPORTED -> "imported"
            SELF -> "self"
        }

    companion object {
        fun fromWireName(name: String): Provenance =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown provenance")
    }
}

/**
 * **The owner decides this one.** One of the three state columns that `FEATURES.md` §3.1 split
 * apart; collapsing them lets a reveal job write the column the owner writes.
 *
 * `archived` and `hidden` are both live rows. Neither is a tombstone (`TECH.md` §5.2): the item
 * is still readable, still exportable, still printable.
 */
@Serializable
enum class Visibility {
    @SerialName("normal") NORMAL,
    @SerialName("archived") ARCHIVED,
    @SerialName("hidden") HIDDEN,
    ;

    val wireName: String
        get() = when (this) {
            NORMAL -> "normal"
            ARCHIVED -> "archived"
            HIDDEN -> "hidden"
        }

    companion object {
        fun fromWireName(name: String): Visibility =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown visibility")
    }
}

/** **The organizer decides this one.** Moderation is per item, because §4.6 moderates every message. */
@Serializable
enum class ModerationState {
    @SerialName("pending") PENDING,
    @SerialName("approved") APPROVED,
    @SerialName("rejected") REJECTED,
    @SerialName("auto_held") AUTO_HELD,
    ;

    val wireName: String
        get() = when (this) {
            PENDING -> "pending"
            APPROVED -> "approved"
            REJECTED -> "rejected"
            AUTO_HELD -> "auto_held"
        }

    companion object {
        fun fromWireName(name: String): ModerationState =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown moderation state")
    }
}

@Serializable
enum class EventDatePrecision {
    @SerialName("day") DAY,
    @SerialName("month") MONTH,
    @SerialName("year") YEAR,
    @SerialName("unknown") UNKNOWN,
    ;

    val wireName: String
        get() = when (this) {
            DAY -> "day"
            MONTH -> "month"
            YEAR -> "year"
            UNKNOWN -> "unknown"
        }

    companion object {
        fun fromWireName(name: String): EventDatePrecision =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown event date precision")
    }
}

/**
 * `blocked` is deliberately absent — it is a [RelationshipState], not a kind. Two columns that
 * can disagree about the most safety-critical fact in the model drift silently
 * (`FEATURES.md` §3.1).
 */
@Serializable
enum class RelationshipKind {
    @SerialName("contributor") CONTRIBUTOR,
    @SerialName("trusted") TRUSTED,
    ;

    val wireName: String
        get() = when (this) {
            CONTRIBUTOR -> "contributor"
            TRUSTED -> "trusted"
        }

    companion object {
        fun fromWireName(name: String): RelationshipKind =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown relationship kind")
    }
}

@Serializable
enum class RelationshipState {
    @SerialName("active") ACTIVE,
    @SerialName("archived") ARCHIVED,
    @SerialName("deceased") DECEASED,
    @SerialName("blocked") BLOCKED,
    ;

    val wireName: String
        get() = when (this) {
            ACTIVE -> "active"
            ARCHIVED -> "archived"
            DECEASED -> "deceased"
            BLOCKED -> "blocked"
        }

    companion object {
        fun fromWireName(name: String): RelationshipState =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown relationship state")
    }
}

/** Empty in v1. The trusted circle fills this at Stage 2 (`FEATURES.md` §4.7). */
@Serializable
enum class RelationshipPermission {
    @SerialName("send_unprompted") SEND_UNPROMPTED,
    @SerialName("escalation_contact") ESCALATION_CONTACT,
    ;

    val wireName: String
        get() = when (this) {
            SEND_UNPROMPTED -> "send_unprompted"
            ESCALATION_CONTACT -> "escalation_contact"
        }

    companion object {
        fun fromWireName(name: String): RelationshipPermission =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown relationship permission")
    }
}

@Serializable
enum class CollectionState {
    @SerialName("draft") DRAFT,
    @SerialName("collecting") COLLECTING,
    @SerialName("moderating") MODERATING,
    @SerialName("scheduled") SCHEDULED,
    @SerialName("revealed") REVEALED,
    @SerialName("cancelled") CANCELLED,
    ;

    val wireName: String
        get() = when (this) {
            DRAFT -> "draft"
            COLLECTING -> "collecting"
            MODERATING -> "moderating"
            SCHEDULED -> "scheduled"
            REVEALED -> "revealed"
            CANCELLED -> "cancelled"
        }

    companion object {
        fun fromWireName(name: String): CollectionState =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown collection state")
    }
}

@Serializable
enum class MediaState {
    @SerialName("pending") PENDING,
    @SerialName("uploaded") UPLOADED,
    @SerialName("missing") MISSING,
    @SerialName("quarantined") QUARANTINED,
    ;

    val wireName: String
        get() = when (this) {
            PENDING -> "pending"
            UPLOADED -> "uploaded"
            MISSING -> "missing"
            QUARANTINED -> "quarantined"
        }

    companion object {
        fun fromWireName(name: String): MediaState =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown media state")
    }
}

@Serializable
enum class SurfacingChannel {
    @SerialName("widget") WIDGET,
    @SerialName("notification") NOTIFICATION,
    @SerialName("in_app") IN_APP,
    ;

    val wireName: String
        get() = when (this) {
            WIDGET -> "widget"
            NOTIFICATION -> "notification"
            IN_APP -> "in_app"
        }

    companion object {
        fun fromWireName(name: String): SurfacingChannel =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown surfacing channel")
    }
}

/**
 * Recurrence, not a flat date list. A death anniversary is annual; a plain list protects the
 * first one and fails on precisely the day the feature exists for (`FEATURES.md` §3.1).
 */
@Serializable
enum class BlackoutRecurrence {
    /** One month/day, every year, forever. */
    @SerialName("annual") ANNUAL,

    /** A single dated span, this year only. */
    @SerialName("once") ONCE,

    /** A month/day span, every year. May wrap the year boundary. */
    @SerialName("annual_window") ANNUAL_WINDOW,
    ;

    val wireName: String
        get() = when (this) {
            ANNUAL -> "annual"
            ONCE -> "once"
            ANNUAL_WINDOW -> "annual_window"
        }

    companion object {
        fun fromWireName(name: String): BlackoutRecurrence =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown blackout recurrence")
    }
}

/** What the owner did after something was surfaced. IDs only — never any content. */
@Serializable
enum class SurfacingOutcome {
    @SerialName("shown") SHOWN,
    @SerialName("opened") OPENED,
    @SerialName("dismissed") DISMISSED,
    @SerialName("next") NEXT,
    ;

    val wireName: String
        get() = when (this) {
            SHOWN -> "shown"
            OPENED -> "opened"
            DISMISSED -> "dismissed"
            NEXT -> "next"
        }

    companion object {
        fun fromWireName(name: String): SurfacingOutcome =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown surfacing outcome")
    }
}

/** Why a row was really removed. A tombstone carries this and nothing else (`TECH.md` §5.2). */
@Serializable
enum class TombstoneReason {
    @SerialName("owner_deleted") OWNER_DELETED,
    @SerialName("contributor_blocked") CONTRIBUTOR_BLOCKED,
    @SerialName("moderation_rejected") MODERATION_REJECTED,
    @SerialName("legal_erasure") LEGAL_ERASURE,
    ;

    val wireName: String
        get() = when (this) {
            OWNER_DELETED -> "owner_deleted"
            CONTRIBUTOR_BLOCKED -> "contributor_blocked"
            MODERATION_REJECTED -> "moderation_rejected"
            LEGAL_ERASURE -> "legal_erasure"
        }

    companion object {
        fun fromWireName(name: String): TombstoneReason =
            entries.firstOrNull { it.wireName == name }
                ?: throw IllegalArgumentException("unknown tombstone reason")
    }
}
