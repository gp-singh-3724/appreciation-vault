package com.example.vault

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList

/**
 * The back stack.
 *
 * One list, one cursor, and a record of which way the last move went so the transition knows
 * whether to run forwards or backwards. `DESIGN.md` §2 names the Android system back gesture as
 * one of the two invisible carve-outs from the identical-on-both rule: it is muscle memory, and
 * *"breaking them gets noticed hardest at exactly the 3am moment the product exists for."*
 * [pop] is what the gesture calls; nothing else needs to know it happened.
 */
@Stable
class AppNavigator internal constructor(initial: List<AvDestination>) {

    private val stack = initial.ifEmpty { listOf(AvDestination.Home) }.toMutableStateList()

    /** Which way the last transition went, so the animation can run in reverse on the way back. */
    var lastMove: AvMove by mutableStateOf(AvMove.Forward)
        private set

    /** What is on screen. */
    val current: AvDestination get() = stack.last()

    /** Whether there is anywhere to go back to. */
    val canPop: Boolean get() = stack.size > 1

    internal fun snapshot(): List<AvDestination> = stack.toList()

    /**
     * Go somewhere.
     *
     * Navigating to the destination already showing is a no-op rather than a second copy on the
     * stack. Double-taps happen, and two identical Readers stacked on each other is a back
     * gesture that appears to do nothing.
     */
    fun go(destination: AvDestination) {
        if (stack.last() == destination) return
        lastMove = AvMove.Forward
        stack.add(destination)
    }

    /**
     * Go somewhere and forget where you were.
     *
     * Used at exactly one seam: the end of a reveal, where `DESIGN.md` §7 says *"the stack
     * settles into the vault — the gift becoming the thing you keep."* Backing out of the vault
     * into the sealed ceremony you just opened would undo that sentence.
     */
    fun replaceAll(destination: AvDestination) {
        lastMove = AvMove.Forward
        stack.clear()
        stack.add(destination)
    }

    /** Back. Returns false when there is nothing to pop, which lets the Activity finish. */
    fun pop(): Boolean {
        if (!canPop) return false
        lastMove = AvMove.Back
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** Back to the vault, from wherever. */
    fun popToHome() {
        if (stack.size == 1 && stack.first() == AvDestination.Home) return
        lastMove = AvMove.Back
        stack.clear()
        stack.add(AvDestination.Home)
    }

    companion object {
        /**
         * Survives configuration change and process death.
         *
         * Only encoded destinations are saved — opaque ids, never content. See the note above
         * the codec in `AppDestination.kt`.
         */
        internal val Saver = listSaver<AppNavigator, String>(
            save = { navigator -> navigator.snapshot().map { it.encode() } },
            restore = { saved -> AppNavigator(saved.map(::decodeDestination)) },
        )
    }
}

/** Which direction the last navigation went. */
enum class AvMove { Forward, Back }

/**
 * The navigator for this composition, restored after a configuration change or process death.
 */
@androidx.compose.runtime.Composable
fun rememberAppNavigator(start: AvDestination = AvDestination.Home): AppNavigator =
    rememberSaveable(saver = AppNavigator.Saver) { AppNavigator(listOf(start)) }
