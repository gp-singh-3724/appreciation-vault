package com.example.vault.shared.surfacing

import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility

/**
 * One item, flattened to exactly what a surfacing decision needs.
 *
 * A projection rather than the [com.example.vault.shared.model.Item] itself, for two reasons:
 * the read query can build it with a join and no body column, and **the engine cannot see any
 * message content**, so there is nothing for it to accidentally rank on or log.
 */
data class SurfacingCandidate(
    val itemId: ItemId,
    val type: ItemType,

    /** The pair that weights are keyed on, with [type]. */
    val authoredByOwner: Boolean,

    val authorPersonId: PersonId?,

    // the three state columns, unmerged
    val visibility: Visibility,
    val moderationState: ModerationState,
    val revealedAt: Timestamp?,

    /** `Consent.surfaceable_unprompted` for this item. */
    val surfaceableUnprompted: Boolean,

    /** The author's standing with this vault. Null when there is no relationship row. */
    val relationshipState: RelationshipState? = null,

    /** `Relationship.surfaceable_unprompted_default` — the bereavement/estrangement control. */
    val relationshipSurfaceableDefault: Boolean = true,

    val eventDate: CalendarDate? = null,

    /** When this device last showed this item, on any channel. Drives [SurfacingRule.minGapHours]. */
    val lastSurfacedAt: Timestamp? = null,
)

/** Everything the engine needs, passed in. No clock, no database, no randomness of its own. */
data class SurfacingRequest(
    val rule: SurfacingRule,
    val prefs: SurfacingPrefs,
    val now: Timestamp,
    val candidates: List<SurfacingCandidate>,
    /**
     * Chooses among equally eligible items. Supplied by the caller (from
     * [com.example.vault.shared.platform.SecureRandom] in production, a constant in tests), so
     * the engine stays a pure function of its arguments.
     */
    val seed: Long = 0L,
)

/** Why nothing was served. Never shown to the owner; this is for the [SurfacingEvent] trail. */
enum class SuppressionReason {
    CHANNEL_DISABLED,
    UNPROMPTED_DISABLED,
    QUIET_HOURS,
    BLACKOUT_DATE,
    NO_ELIGIBLE_ITEMS,
    ALL_RECENTLY_SURFACED,
}

sealed class SurfacingDecision {
    /** Exactly one item. Never a list — `FEATURES.md` §4.4, and `DESIGN.md` §13: no feed. */
    data class Serve(val itemId: ItemId) : SurfacingDecision()

    data class Suppressed(val reason: SuppressionReason) : SurfacingDecision()
}

/**
 * The rules engine. Pure functions, no I/O (`TECH.md` §4).
 *
 * It answers one question — *which item, if any, right now, on this channel* — and it is the
 * layer that carries the product to Stage 3 without a rewrite (`FEATURES.md` §2, P2). It must
 * behave identically on every platform, which is why nothing in here reads a clock or a
 * database.
 *
 * ### The ordering guarantee
 *
 * **Others' words always outrank the owner's own** (`FEATURES.md` §1.1). That is implemented as a
 * hard tier, not as a large weight: if a single eligible item was authored by someone else, no
 * self-authored item can be served. A weight, however heavy, still loses sometimes — and the
 * failure mode it protects against is the vault quietly becoming a mirror at the exact moment
 * the owner needed to hear from somebody else.
 *
 * Weights on `(authored_by_owner, type)` then order within a tier, which is where the pair keying
 * earns itself: a friend's `note` and a note-to-self are the same type and must not weigh the
 * same.
 */
object SurfacingEngine {

    fun select(request: SurfacingRequest): SurfacingDecision {
        val rule = request.rule

        if (!rule.enabled) return SurfacingDecision.Suppressed(SuppressionReason.CHANNEL_DISABLED)
        if (!request.prefs.unpromptedEnabled) {
            return SurfacingDecision.Suppressed(SuppressionReason.UNPROMPTED_DISABLED)
        }

        val zone = request.prefs.timezone

        val localTime = LocalCalendar.timeAt(request.now, zone)
        if (rule.quietHours?.contains(localTime) == true) {
            return SurfacingDecision.Suppressed(SuppressionReason.QUIET_HOURS)
        }

        val localDate = LocalCalendar.dateAt(request.now, zone)
        if (rule.blackoutDates.any { it.covers(localDate) }) {
            return SurfacingDecision.Suppressed(SuppressionReason.BLACKOUT_DATE)
        }

        val eligible = request.candidates.filter { isEligible(it, request) }
        if (eligible.isEmpty()) {
            return SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS)
        }

        val rotated = eligible.filter { withinRotation(it, request) }
        if (rotated.isEmpty()) {
            return SurfacingDecision.Suppressed(SuppressionReason.ALL_RECENTLY_SURFACED)
        }

        // The tier. Others' words first, and only if there are none does the owner's own material
        // become reachable at all.
        val fromOthers = rotated.filterNot { it.authoredByOwner }
        val tier = if (fromOthers.isNotEmpty()) fromOthers else rotated

        return SurfacingDecision.Serve(pickWeighted(tier, request))
    }

    /**
     * Everything that makes an item ineligible, in the order it is cheapest to check. Every one
     * of these is a *hard* gate — no weight can outvote them.
     */
    private fun isEligible(candidate: SurfacingCandidate, request: SurfacingRequest): Boolean {
        // The OWNER's column. Archived and hidden are both out of unprompted rotation; both rows
        // still exist, are still readable in the vault, and are still exportable and printable.
        if (candidate.visibility != Visibility.NORMAL) return false

        // The ORGANIZER's column.
        if (candidate.moderationState != ModerationState.APPROVED) return false

        // The CLOCK's column. Nothing surfaces before its reveal.
        val revealedAt = candidate.revealedAt ?: return false
        if (revealedAt > request.now) return false

        // Per-item consent (P3).
        if (!candidate.surfaceableUnprompted) return false

        // Per-person standing. Two hard gates, for two different reasons.
        //
        // BLOCKED never surfaces, whatever the owner's other settings say.
        if (candidate.relationshipState == RelationshipState.BLOCKED) return false

        // DECEASED never surfaces UNPROMPTED. `FEATURES.md` §4.6 — *"Deceased-contributor
        // handling — never surprise, always opt-in"* — and `IDEA.md` §6.2: a surprise carrying a
        // dead parent's words is *"either the most valuable thing in the app or a cruelty —
        // determined entirely by whether the user chose it."*
        //
        // It is gated here rather than left to [SurfacingCandidate.relationshipSurfaceableDefault]
        // because that column **defaults to true**. "Always opt-in" and "a flag that is already
        // on" are incompatible: a relationship row that arrives saying `deceased` without anybody
        // having touched the switch reads as consent that was never given, and this engine cannot
        // tell a default apart from a decision. So until there is a column that records an
        // affirmative *yes, send me her words unasked*, the state itself is the answer.
        //
        // **This gate costs the owner nothing they can see.** It is scoped to the unprompted path:
        // `select` is what a widget and a notification ask, and nothing else calls it. Reading
        // their words, reading the whole person end to end, the export and the print are all
        // untouched, and `AppVaultHost.askForOne` — the owner tapping *Read one* — does not come
        // through here at all, by the design stated in its own KDoc. Arriving unasked is the only
        // thing refused.
        if (candidate.relationshipState == RelationshipState.DECEASED) return false

        // The per-person override, beneath both of the above. It exists for bereavement and
        // estrangement: an archived contributor's words are the owner's to silence, and this is
        // the switch. It is a CEILING — a false here cannot be outvoted by a per-item
        // `surfaceableUnprompted` of true, because both are `&&`-ed gates on this path and
        // neither is a weight. See `AppVaultHost.setPersonSurfaceable` for the write.
        if (!candidate.relationshipSurfaceableDefault) return false

        // The owner's master switch for their own material.
        if (candidate.authoredByOwner && !request.prefs.includeOwnMaterial) return false

        // The rule's own filter. An empty set means "no restriction", not "nothing".
        val filter = request.rule.filter
        if (filter.types.isNotEmpty() && candidate.type !in filter.types) return false
        if (filter.people.isNotEmpty()) {
            val author = candidate.authorPersonId ?: return false
            if (author !in filter.people) return false
        }
        if (filter.dateRanges.isNotEmpty()) {
            val eventDate = candidate.eventDate ?: return false
            if (filter.dateRanges.none { it.contains(eventDate) }) return false
        }

        // A zero weight is a way to say "never this pair", so honour it as a gate.
        return request.rule.weightFor(candidate.authoredByOwner, candidate.type) > 0
    }

    /** Rotation: an item shown less than `min_gap_hours` ago is not eligible again yet. */
    private fun withinRotation(candidate: SurfacingCandidate, request: SurfacingRequest): Boolean {
        val minGap = request.rule.minGapHours
        if (minGap <= 0) return true
        val last = candidate.lastSurfacedAt ?: return true
        if (last > request.now) return true // a clock that went backwards must not freeze rotation
        return last.hoursUntil(request.now) >= minGap
    }

    /**
     * Weighted choice, deterministic in [SurfacingRequest.seed].
     *
     * Candidates are sorted by id first so the result does not depend on the order the database
     * happened to return rows in; two devices given the same vault state and the same seed make
     * the same choice, which is what makes this testable and what makes a widget and the in-app
     * reader agree.
     */
    private fun pickWeighted(
        candidates: List<SurfacingCandidate>,
        request: SurfacingRequest,
    ): ItemId {
        val ordered = candidates.sortedBy { it.itemId.value }
        val weights = ordered.map { request.rule.weightFor(it.authoredByOwner, it.type).toLong() }
        val total = weights.sum()
        if (total <= 0L) return ordered.first().itemId

        var target = mix(request.seed).mod(total)
        for (index in ordered.indices) {
            target -= weights[index]
            if (target < 0L) return ordered[index].itemId
        }
        return ordered.last().itemId
    }

    /**
     * SplitMix64 finalizer. A seed of 0, 1, 2… must not produce a run of the same item, and the
     * low bits of a raw counter do exactly that.
     */
    private fun mix(seed: Long): Long {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
