package com.example.vault.android.ui.reveal

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The reveal, as a state machine. No composables, no timers, no animation — so the choreography
 * can be reasoned about, and tested, without a frame clock.
 *
 * `DESIGN.md` §7, in order:
 *
 * | phase | what is happening |
 * | --- | --- |
 * | [SEALED] | the pile, closed. Who wrote, in words. Nothing has moved. |
 * | [HOLDING] | **the held pause.** "Anticipation is most of the ceremony." Nothing happens here on purpose, and it is the longest single beat. |
 * | [READING] | cards arrive and settle with weight, one at a time, **advanced by the reader**. Never on a timer. |
 * | [GATHERING] | the stack settles into the vault: the gift becoming the thing you keep. The one movement the reader does not drive. |
 * | [SETTLED] | "These are yours now." |
 *
 * ## Why the timers live outside
 *
 * Every beat is started by the screen — a `LaunchedEffect` and a `delay` — and reported back
 * here as [heldPauseElapsed] / [beatElapsed] / [gathered]. The machine decides *what may happen
 * next*; the composition decides *when*. That split is what makes every rule below a plain unit
 * test rather than something that needs a virtual clock and a `MonotonicFrameClock`.
 *
 * It also keeps one property true by construction: **the reveal only ever moves forward when the
 * reader asks.** There is no path in this file where a timer advances a card.
 *
 * The [RevealPlan] is deliberately *not* held here. Nothing in this class needs a duration, and
 * keeping the plan outside means a reader who turns Reduce Motion on half way through gets the
 * reduced variant from the next card onward — without the ceremony restarting, which would be a
 * worse answer than either.
 */
@Stable
class RevealCeremony(count: Int) {

    val count: Int = count.coerceAtLeast(0)

    var phase: RevealPhase by mutableStateOf(RevealPhase.SEALED)
        private set

    /** Index of the card being read. `-1` until the seal is broken. */
    var index: Int by mutableIntStateOf(-1)
        private set

    /**
     * True while the per-card beat is still running.
     *
     * It gates the pace so the ceremony cannot be mashed through. It never delays the *response*
     * to a tap — an early tap is ignored, not queued — because a tap that appears to do something
     * later reads as a broken screen.
     */
    var settling: Boolean by mutableStateOf(false)
        private set

    /**
     * Bumped every time the reader moves, so the screen's beat coroutine can tell its own
     * elapsed-beat callback from a stale one left by the previous card.
     */
    var beat: Int by mutableIntStateOf(0)
        private set

    val canAdvance: Boolean get() = phase == RevealPhase.READING && !settling

    val isLast: Boolean get() = index >= count - 1

    /** True while a card is on screen to be read — what the advance affordance is gated on. */
    val isReading: Boolean get() = phase == RevealPhase.READING

    /**
     * Breaks the seal. The held pause starts here and **nothing else happens yet**.
     *
     * @return true when this call actually opened the reveal, so the caller can record the
     *   opening exactly once.
     */
    fun open(): Boolean {
        if (phase != RevealPhase.SEALED) return false
        if (count == 0) {
            // Nothing to read is still an occasion, not an error page.
            phase = RevealPhase.SETTLED
            return true
        }
        phase = RevealPhase.HOLDING
        return true
    }

    /** The held pause is over. The first card arrives. */
    fun heldPauseElapsed() {
        if (phase != RevealPhase.HOLDING) return
        phase = RevealPhase.READING
        index = 0
        startBeat()
    }

    /**
     * The reader asking for the next card. The only way the reveal moves forward.
     *
     * @return true when the reveal moved, so the caller does not fire a haptic for a tap that was
     *   refused.
     */
    fun advance(): Boolean {
        if (!canAdvance) return false
        if (isLast) {
            phase = RevealPhase.GATHERING
            settling = true
            beat += 1
            return true
        }
        index += 1
        startBeat()
        return true
    }

    /**
     * The per-card beat has elapsed for [forBeat]. A beat from a card the reader has already left
     * is ignored, which is what stops a fast reader unlocking the next tap early.
     */
    fun beatElapsed(forBeat: Int) {
        if (forBeat == beat && phase == RevealPhase.READING) settling = false
    }

    /** The gather has finished. The stack is in the vault. */
    fun gathered() {
        if (phase != RevealPhase.GATHERING) return
        phase = RevealPhase.SETTLED
        settling = false
    }

    private fun startBeat() {
        settling = true
        beat += 1
    }
}

/** Where the ceremony is. Ordered as it happens. */
enum class RevealPhase {
    SEALED,
    HOLDING,
    READING,
    GATHERING,
    SETTLED,
    ;

    /** The pile of unopened cards is on screen. */
    val showsPile: Boolean get() = this == SEALED || this == HOLDING

    /** The real cards are on screen — including through [SETTLED], where they dissolve. */
    val showsStack: Boolean get() = this == READING || this == GATHERING || this == SETTLED
}
