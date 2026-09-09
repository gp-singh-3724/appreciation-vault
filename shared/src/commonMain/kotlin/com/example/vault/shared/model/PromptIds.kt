package com.example.vault.shared.model

/**
 * The prompt anchors, as stable ids.
 *
 * `Item.prompt_id` is `NOT NULL`, so self-authored material carries a sentinel rather than a
 * null. Without that, the Stage 2 themes `GROUP BY` silently drops every self-authored item
 * (`FEATURES.md` §3.1), and prompt-level results are the most valuable output of Stage 0
 * (`PROMPTS.md` §7).
 *
 * **These ids never change.** The wording behind them can, via `Item.prompt_version` — that is
 * exactly what the version is for. Renaming an id would orphan every message written under it.
 *
 * No prompt *text* lives here. Copy is translated, versioned and owned by the presentation layer
 * (`PROMPTS.md` §6); the shared module only needs to know which anchor produced which item.
 */
object PromptIds {

    /** `PROMPTS.md` §2 anchor 1 — the highest-yield anchor, listed first. */
    val SHOWED_UP: PromptId = PromptId("anchor.showed_up")

    /** Anchor 2 — fields inverted, instance before trait. */
    val GOOD_AT_WITHOUT_REALISING: PromptId = PromptId("anchor.good_at_without_realising")

    /** Anchor 3 — "still think about" selects for durability, not pleasantness. */
    val STILL_THINK_ABOUT: PromptId = PromptId("anchor.still_think_about")

    /** Anchor 4 — near-verbatim words; the strongest specificity forcing device in the set. */
    val SOMETHING_SAID: PromptId = PromptId("anchor.something_said")

    /** Anchor 5 — a counterfactual cannot be answered without naming what could have gone wrong. */
    val WOULD_HAVE_GONE_WORSE: PromptId = PromptId("anchor.would_have_gone_worse")

    /** Always present, always last, never the default. An escape hatch, not an option. */
    val SOMETHING_ELSE: PromptId = PromptId("anchor.something_else")

    /** The five real anchors, in the order they are offered. Ordering is itself a lever (§7). */
    val ANCHORS: List<PromptId> = listOf(
        SHOWED_UP,
        GOOD_AT_WITHOUT_REALISING,
        STILL_THINK_ABOUT,
        SOMETHING_SAID,
        WOULD_HAVE_GONE_WORSE,
    )

    /** Everything offered to a contributor, escape hatch last. */
    val OFFERED: List<PromptId> = ANCHORS + SOMETHING_ELSE

    // ── sentinels: material the owner added, which no contributor prompt produced ──

    val SELF_PHOTO: PromptId = PromptId("self.photo")
    val SELF_NOTE: PromptId = PromptId("self.note")
    val SELF_MILESTONE: PromptId = PromptId("self.milestone")
    val IMPORT_SCREENSHOT: PromptId = PromptId("import.screenshot")

    val SENTINELS: List<PromptId> = listOf(
        SELF_PHOTO,
        SELF_NOTE,
        SELF_MILESTONE,
        IMPORT_SCREENSHOT,
    )

    /** True when this item came from a real contributor anchor rather than a sentinel. */
    fun isAnchor(promptId: PromptId): Boolean = promptId in OFFERED

    /** The sentinel to stamp on owner-added material of a given type. */
    fun sentinelFor(type: ItemType, provenance: Provenance): PromptId = when {
        provenance == Provenance.IMPORTED -> IMPORT_SCREENSHOT
        type == ItemType.PHOTO -> SELF_PHOTO
        type == ItemType.MILESTONE -> SELF_MILESTONE
        else -> SELF_NOTE
    }
}
