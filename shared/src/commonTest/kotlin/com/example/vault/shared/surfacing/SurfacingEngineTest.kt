package com.example.vault.shared.surfacing

import com.example.vault.shared.FRIEND
import com.example.vault.shared.OWNER
import com.example.vault.shared.VAULT
import com.example.vault.shared.at
import com.example.vault.shared.model.BlackoutDate
import com.example.vault.shared.model.BlackoutRecurrence
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.QuietHours
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingChannel
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SurfacingEngineTest {

    private val kolkata = TimeZoneId("Asia/Kolkata")

    private fun rule(
        quietHours: QuietHours? = null,
        blackouts: List<BlackoutDate> = emptyList(),
        minGapHours: Int = 0,
    ) = SurfacingRule(
        id = SurfacingRuleId("rule-widget"),
        vaultId = VAULT,
        channel = SurfacingChannel.WIDGET,
        enabled = true,
        quietHours = quietHours,
        blackoutDates = blackouts,
        minGapHours = minGapHours,
    )

    private val prefs = SurfacingPrefs(
        unpromptedEnabled = true,
        includeOwnMaterial = true,
        timezone = kolkata,
    )

    private fun candidate(
        id: String,
        authoredByOwner: Boolean = false,
        type: ItemType = ItemType.APPRECIATION,
        visibility: Visibility = Visibility.NORMAL,
        moderationState: ModerationState = ModerationState.APPROVED,
        revealedAt: Long? = 0L,
        surfaceable: Boolean = true,
        relationshipState: RelationshipState? = RelationshipState.ACTIVE,
        relationshipDefault: Boolean = true,
        lastSurfacedAt: Long? = null,
    ) = SurfacingCandidate(
        itemId = ItemId(id),
        type = type,
        authoredByOwner = authoredByOwner,
        authorPersonId = if (authoredByOwner) OWNER else FRIEND,
        visibility = visibility,
        moderationState = moderationState,
        revealedAt = revealedAt?.let { at(it) },
        surfaceableUnprompted = surfaceable,
        relationshipState = relationshipState,
        relationshipSurfaceableDefault = relationshipDefault,
        lastSurfacedAt = lastSurfacedAt?.let { at(it) },
    )

    /** 2026-09-08, 14:00 in Kolkata (08:30 UTC). */
    private val middayLocal = Timestamp.parse("2026-09-08T08:30:00Z")

    private fun select(
        candidates: List<SurfacingCandidate>,
        rule: SurfacingRule = rule(),
        now: Timestamp = middayLocal,
        seed: Long = 1L,
        prefs: SurfacingPrefs = this.prefs,
    ) = SurfacingEngine.select(SurfacingRequest(rule, prefs, now, candidates, seed))

    // -----------------------------------------------------------------------------------------
    // FEATURES.md §1.1 — others' words always outrank the owner's own
    // -----------------------------------------------------------------------------------------

    @Test
    fun a_single_message_from_someone_else_beats_any_amount_of_the_owners_own_material() {
        val candidates = buildList {
            repeat(50) { add(candidate("own-$it", authoredByOwner = true, type = ItemType.NOTE)) }
            add(candidate("friend-1"))
        }

        // Every seed, not one lucky one. This is a tier, not a heavy weight, precisely so that
        // the vault cannot quietly become a mirror at the moment the owner needed to hear from
        // somebody else.
        for (seed in 0L until 200L) {
            val decision = select(candidates, seed = seed)
            assertEquals(
                SurfacingDecision.Serve(ItemId("friend-1")),
                decision,
                "seed $seed served the owner's own material over a friend's",
            )
        }
    }

    @Test
    fun the_owners_own_material_is_reachable_when_there_is_nothing_else() {
        val decision = select(listOf(candidate("own-1", authoredByOwner = true, type = ItemType.NOTE)))
        assertEquals(SurfacingDecision.Serve(ItemId("own-1")), decision)
    }

    @Test
    fun the_owner_can_switch_their_own_material_off_entirely() {
        val decision = select(
            listOf(candidate("own-1", authoredByOwner = true)),
            prefs = prefs.copy(includeOwnMaterial = false),
        )
        assertEquals(SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), decision)
    }

    @Test
    fun weights_are_keyed_on_the_pair_not_on_the_type_alone() {
        // Same type, different author. A friend's note and a note to self must not weigh the same.
        val r = rule()
        assertTrue(
            r.weightFor(authoredByOwner = false, type = ItemType.NOTE) >
                r.weightFor(authoredByOwner = true, type = ItemType.NOTE),
        )
    }

    @Test
    fun a_zero_weight_means_never_not_rarely() {
        val r = rule().copy(
            weights = SurfacingRule.DEFAULT_WEIGHTS.map {
                if (it.type == ItemType.PHOTO && !it.authoredByOwner) it.copy(weight = 0) else it
            },
        )
        val decision = select(listOf(candidate("photo-1", type = ItemType.PHOTO)), rule = r)
        assertEquals(SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), decision)
    }

    // -----------------------------------------------------------------------------------------
    // The three state columns, and consent
    // -----------------------------------------------------------------------------------------

    @Test
    fun a_hidden_item_is_never_served() {
        val decision = select(listOf(candidate("item-1", visibility = Visibility.HIDDEN)))
        assertEquals(SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), decision)
    }

    @Test
    fun an_archived_item_is_out_of_rotation_but_that_is_all_it_is() {
        // Out of unprompted rotation, still a live row: the export and print queries in item.sq
        // deliberately still include it.
        val decision = select(listOf(candidate("item-1", visibility = Visibility.ARCHIVED)))
        assertEquals(SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), decision)
    }

    @Test
    fun an_unmoderated_or_rejected_item_is_never_served() {
        for (state in listOf(ModerationState.PENDING, ModerationState.AUTO_HELD, ModerationState.REJECTED)) {
            val decision = select(listOf(candidate("item-1", moderationState = state)))
            assertEquals(
                SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), decision,
                "moderation state $state escaped the gate",
            )
        }
    }

    @Test
    fun nothing_surfaces_before_the_clock_says_so() {
        val notYet = select(listOf(candidate("item-1", revealedAt = middayLocal.epochMillis + 1)))
        assertEquals(SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), notYet)

        val never = select(listOf(candidate("item-1", revealedAt = null)))
        assertEquals(SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS), never)
    }

    @Test
    fun consent_and_relationship_state_both_gate_unprompted_surfacing() {
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS),
            select(listOf(candidate("item-1", surfaceable = false))),
        )
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS),
            select(listOf(candidate("item-1", relationshipState = RelationshipState.BLOCKED))),
        )
    }

    /**
     * `FEATURES.md` §4.6: *"Deceased-contributor handling — never surprise, always opt-in."*
     *
     * **This test used to assert the opposite of its second half**, and that is the defect it now
     * pins. It read `relationshipDefault = true` as an opt-in and required the engine to serve —
     * but that column's schema default *is* `true`, so every relationship row that arrives saying
     * `deceased` without anybody having touched the switch satisfied it. "Always opt-in" and "a
     * flag that is already on" cannot both be true, and the engine has no way to tell a default
     * apart from a decision.
     *
     * So the state is now its own gate, and it is *not* treated identically to `ACTIVE`. Nothing
     * reachable loses anything by it — no client can set `DECEASED` at all yet — and a widget is
     * the first thing that would have read the old answer out loud, unasked, at a moment nobody
     * chose.
     */
    @Test
    fun a_deceased_contributors_words_never_arrive_unasked() {
        val optedOut = candidate(
            "item-1",
            relationshipState = RelationshipState.DECEASED,
            relationshipDefault = false,
        )
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS),
            select(listOf(optedOut)),
        )

        // And the default-true case, which is the one that used to surface.
        val defaultedOn = optedOut.copy(relationshipSurfaceableDefault = true)
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS),
            select(listOf(defaultedOn)),
            "a column default is not consent to be surprised by a dead person's words",
        )

        // The identical row with the state left alone still surfaces, so what is being gated is
        // the standing and not something broader.
        assertEquals(
            SurfacingDecision.Serve(ItemId("item-1")),
            select(listOf(defaultedOn.copy(relationshipState = RelationshipState.ACTIVE))),
        )
    }

    // -----------------------------------------------------------------------------------------
    // Quiet hours
    // -----------------------------------------------------------------------------------------

    @Test
    fun quiet_hours_are_evaluated_in_the_owners_local_wall_clock() {
        val night = rule(quietHours = QuietHours(TimeOfDay(22, 0), TimeOfDay(7, 0)))

        // 2026-09-08T20:00Z is 01:30 on the 9th in Kolkata — inside the window. Evaluated in UTC
        // it would be 20:00 and outside it, which is the bug this asserts against.
        val insideWindow = Timestamp.parse("2026-09-08T20:00:00Z")
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.QUIET_HOURS),
            select(listOf(candidate("item-1")), rule = night, now = insideWindow),
        )

        assertEquals(
            SurfacingDecision.Serve(ItemId("item-1")),
            select(listOf(candidate("item-1")), rule = night, now = middayLocal),
        )
    }

    @Test
    fun a_quiet_window_that_wraps_midnight_covers_both_sides_of_it() {
        val window = QuietHours(TimeOfDay(22, 0), TimeOfDay(7, 0))
        assertTrue(window.contains(TimeOfDay(23, 30)))
        assertTrue(window.contains(TimeOfDay(3, 0)))
        assertTrue(window.contains(TimeOfDay(22, 0)))
        assertTrue(!window.contains(TimeOfDay(7, 0)))
        assertTrue(!window.contains(TimeOfDay(12, 0)))
    }

    // -----------------------------------------------------------------------------------------
    // Blackout dates — FEATURES.md §3.1: a flat list fails in year two
    // -----------------------------------------------------------------------------------------

    @Test
    fun an_annual_blackout_still_holds_in_year_two() {
        val anniversary = rule(
            blackouts = listOf(
                BlackoutDate(BlackoutRecurrence.ANNUAL, CalendarDate(2026, 9, 8)),
            ),
        )

        val firstYear = Timestamp.parse("2026-09-08T08:30:00Z")
        val secondYear = Timestamp.parse("2027-09-08T08:30:00Z")
        val tenthYear = Timestamp.parse("2036-09-08T08:30:00Z")

        for (instant in listOf(firstYear, secondYear, tenthYear)) {
            assertEquals(
                SurfacingDecision.Suppressed(SuppressionReason.BLACKOUT_DATE),
                select(listOf(candidate("item-1")), rule = anniversary, now = instant),
                "the anniversary must recur; a flat date list is what fails here",
            )
        }

        val dayAfter = Timestamp.parse("2027-09-09T08:30:00Z")
        assertEquals(
            SurfacingDecision.Serve(ItemId("item-1")),
            select(listOf(candidate("item-1")), rule = anniversary, now = dayAfter),
        )
    }

    @Test
    fun a_once_blackout_does_not_recur() {
        val once = rule(
            blackouts = listOf(BlackoutDate(BlackoutRecurrence.ONCE, CalendarDate(2026, 9, 8))),
        )
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.BLACKOUT_DATE),
            select(listOf(candidate("item-1")), rule = once, now = Timestamp.parse("2026-09-08T08:30:00Z")),
        )
        assertEquals(
            SurfacingDecision.Serve(ItemId("item-1")),
            select(listOf(candidate("item-1")), rule = once, now = Timestamp.parse("2027-09-08T08:30:00Z")),
        )
    }

    @Test
    fun an_annual_window_wraps_the_year_boundary() {
        // Christmas to New Year, every year.
        val window = BlackoutDate(
            BlackoutRecurrence.ANNUAL_WINDOW,
            CalendarDate(2026, 12, 24),
            CalendarDate(2027, 1, 2),
        )
        assertTrue(window.covers(CalendarDate(2029, 12, 31)))
        assertTrue(window.covers(CalendarDate(2030, 1, 1)))
        assertTrue(window.covers(CalendarDate(2030, 12, 24)))
        assertTrue(!window.covers(CalendarDate(2030, 1, 3)))
        assertTrue(!window.covers(CalendarDate(2030, 6, 1)))
    }

    // -----------------------------------------------------------------------------------------
    // Rotation
    // -----------------------------------------------------------------------------------------

    @Test
    fun an_item_shown_inside_min_gap_hours_is_not_shown_again_yet() {
        val gapped = rule(minGapHours = 72)
        val recent = candidate(
            "item-1",
            lastSurfacedAt = middayLocal.plusHours(-24).epochMillis,
        )
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.ALL_RECENTLY_SURFACED),
            select(listOf(recent), rule = gapped),
        )

        val old = recent.copy(lastSurfacedAt = middayLocal.plusHours(-73))
        assertEquals(SurfacingDecision.Serve(ItemId("item-1")), select(listOf(old), rule = gapped))
    }

    @Test
    fun rotation_moves_on_rather_than_repeating_the_same_item() {
        val gapped = rule(minGapHours = 72)
        val candidates = listOf(
            candidate("item-1", lastSurfacedAt = middayLocal.plusHours(-1).epochMillis),
            candidate("item-2"),
        )
        assertEquals(SurfacingDecision.Serve(ItemId("item-2")), select(candidates, rule = gapped))
    }

    @Test
    fun a_clock_that_went_backwards_does_not_freeze_rotation() {
        val gapped = rule(minGapHours = 72)
        val future = candidate("item-1", lastSurfacedAt = middayLocal.plusHours(48).epochMillis)
        assertEquals(SurfacingDecision.Serve(ItemId("item-1")), select(listOf(future), rule = gapped))
    }

    // -----------------------------------------------------------------------------------------
    // Switches, determinism, and the constitution
    // -----------------------------------------------------------------------------------------

    @Test
    fun nothing_surfaces_unprompted_until_the_owner_turns_it_on() {
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.UNPROMPTED_DISABLED),
            select(listOf(candidate("item-1")), prefs = prefs.copy(unpromptedEnabled = false)),
        )
        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.CHANNEL_DISABLED),
            select(listOf(candidate("item-1")), rule = rule().copy(enabled = false)),
        )
    }

    @Test
    fun the_same_state_and_seed_always_produce_the_same_choice() {
        val candidates = (1..20).map { candidate("item-$it") }
        val first = select(candidates, seed = 4242L)
        repeat(5) { assertEquals(first, select(candidates.reversed(), seed = 4242L)) }
    }

    @Test
    fun consecutive_seeds_do_not_produce_a_run_of_the_same_item() {
        val candidates = (1..8).map { candidate("item-$it", type = ItemType.APPRECIATION) }
        val served = (0L until 32L).map { select(candidates, seed = it) }.toSet()
        assertTrue(served.size > 1, "a counter seed must not collapse to one item")
    }

    @Test
    fun the_engine_serves_one_item_and_never_a_list() {
        // DESIGN.md §13: no feed, ever. The return type is the enforcement; this is the reminder.
        val decision = select((1..40).map { candidate("item-$it") })
        assertTrue(decision is SurfacingDecision.Serve)
    }
}
