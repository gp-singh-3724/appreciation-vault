package com.example.vault.android.ui.reveal

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.vault.android.design.AvShapes
import com.example.vault.android.design.spec
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.cardMaxWidth
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.android.ui.support.rememberReducedMotion
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The reveal ceremony. `design/Main.dc.html` is the visual and motion spec; `DESIGN.md` §7 is the
 * written one; `web/src/lib/components/reveal/Reveal.svelte` is the same screen on the other
 * platform, and §2 chose identical design on both — so the choreography, the geometry and the
 * phases here are the web's, by value.
 *
 * *"The one place expressive design is correct. Built from choreography, since there is no
 * imagery."* Everything on this screen is type, one card material and motion. There is no
 * illustration, no stock image, no gradient standing in for a photograph and no texture bitmap
 * anywhere in the feature.
 *
 * ## What this screen deliberately does not have
 *
 * The artboard carries a `"1 of 6"` line beneath the stack marks. It is not implemented, and that
 * is the single deviation from the artboard here as on the web. `DESIGN.md` §13 is a constitution:
 * *"No counters, streaks or badges. A number turns love into a score, and the moment someone reads
 * their vault as a score the premise is dead."* The sealed line says who wrote in **words** ("and
 * three others"), which is a sentence rather than a score. There is also no share prompt, no next
 * step, no badge and no red dot.
 *
 * ## Parameterised, not hardcoded
 *
 * Nothing here knows what a birthday is. The occasion resolves to an intensity through the tokens
 * ([RevealPlan]), and Stage 2's "someone going through a hard time" already resolves to `gentle`
 * with no change in this file. Reduce Motion resolves into the same plan object, so the reduced
 * variant cannot be forgotten in one branch.
 *
 * This is also the one screen allowed to name `ceremonyRise` and `ceremonySettle`:
 * `ui.support.Motion` withholds them on purpose, because §6 permits celebratory motion in the
 * reveal and nowhere else. They arrive here only through [RevealPlan], never by name.
 *
 * @param onOpened fired once, when the reader breaks the seal, so the server can record it.
 * @param onSettled fired once the stack has settled into the vault.
 * @param onOpenVault the quiet way onward, if this reader has a vault to go to. No call to action.
 */
@Composable
fun RevealScreen(
    payload: RevealPayload,
    modifier: Modifier = Modifier,
    onOpened: () -> Unit = {},
    onSettled: () -> Unit = {},
    onOpenVault: (() -> Unit)? = null,
) {
    val colours = palette()
    val context = LocalContext.current
    val reduceMotion = rememberReducedMotion()

    val plan = remember(payload.occasion, payload.alreadyOpened, reduceMotion) {
        RevealPlan.forOccasion(payload.occasion, reduceMotion, payload.alreadyOpened)
    }
    val ceremony = remember(payload) { RevealCeremony(payload.messages.size) }

    // One value drives every card, which is what makes the stack move together like paper rather
    // than like a carousel of independent screens (`DESIGN.md` §6).
    val position = remember(ceremony) { Animatable(-1f) }
    val gather = remember(ceremony) { Animatable(0f) }

    val haptics = remember(context) { RevealHaptics(context) }
    val sound = remember(context) { RevealSound(context) }
    var soundOn by remember(sound) { mutableStateOf(sound.isEnabled()) }
    DisposableEffect(sound) { onDispose { sound.release() } }

    // The held pause, the gather, and the end. Everything that is not the reader's own tap.
    LaunchedEffect(ceremony, ceremony.phase, plan) {
        when (ceremony.phase) {
            RevealPhase.HOLDING -> {
                delay(plan.heldPauseMs.toLong())
                ceremony.heldPauseElapsed()
            }

            RevealPhase.GATHERING -> {
                if (plan.crossFade) {
                    delay(plan.crossFadeMs.coerceAtLeast(1).toLong())
                } else {
                    // The heavier of the two springs: this is the stack being put down, not a
                    // card being turned.
                    gather.animateTo(1f, plan.settle.spec())
                }
                haptics.softImpact(plan.haptics)
                sound.playSettle(soundOn)
                ceremony.gathered()
            }

            RevealPhase.SETTLED -> onSettled()

            else -> Unit
        }
    }

    /*
     * One card's arrival.
     *
     * The BEAT is measured from the reader's own tap, not from the moment the movement finishes:
     * the ceremony springs take the better part of a second to come fully to rest, and gating the
     * next tap on that would leave a reader tapping at a card that is visibly already in place —
     * which reads as a broken screen, not as ceremony. The pause is the pacing; the spring is the
     * weight.
     */
    LaunchedEffect(ceremony, ceremony.beat, plan) {
        if (ceremony.beat == 0 || ceremony.phase != RevealPhase.READING) return@LaunchedEffect
        val beat = ceremony.beat
        val target = ceremony.index.toFloat()

        launch {
            delay(plan.perCardPauseMs.toLong())
            ceremony.beatElapsed(beat)
        }

        if (plan.crossFade) {
            position.snapTo(target)
            delay(plan.crossFadeMs.toLong())
        } else {
            position.animateTo(target, plan.entry.spec())
        }

        // `DESIGN.md` §7 — haptics on each settle. Sound only if the reader asked for it.
        haptics.softImpact(plan.haptics)
        sound.playSettle(soundOn)
    }

    VaultScreen(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween,
    ) { contentWidth ->

        VaultText(
            text = eyebrow(payload),
            token = AvType.eyebrow,
            colour = colours.inkDim.c(),
        )

        Stage(
            payload = payload,
            plan = plan,
            ceremony = ceremony,
            position = position.value,
            gather = gather.value,
            reduceMotion = reduceMotion,
            contentWidthMax = cardMaxWidth(contentWidth),
        )

        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (ceremony.phase) {
                RevealPhase.SEALED -> Sealed(
                    payload = payload,
                    soundOffered = plan.soundOffered,
                    soundOn = soundOn,
                    onOpen = { if (ceremony.open()) onOpened() },
                    onToggleSound = {
                        soundOn = !soundOn
                        sound.setEnabled(soundOn)
                        // Turning it on is itself the gesture, and hearing the tone once is the
                        // only way to judge whether it is wanted in this room.
                        sound.playSettle(soundOn)
                    },
                )

                // Nothing under the pile while it is held. The pause is the whole of this beat.
                RevealPhase.HOLDING -> Gap(AvSpacing.Scale.xl)

                RevealPhase.READING, RevealPhase.GATHERING ->
                    StackEdges(count = payload.messages.size, index = ceremony.index)

                RevealPhase.SETTLED -> Settled(onOpenVault = onOpenVault)
            }
        }
    }
}

/**
 * Where the cards are.
 *
 * The advance affordance sits **over** the stage rather than on a card: `DESIGN.md` §3 forbids
 * affordance chrome on the object itself, so nothing inside a card is tappable. It is invisible
 * and covers the stage, so a tap anywhere moves the reveal on — which is what the artboard does —
 * while TalkBack still gets a real, labelled control.
 *
 * ## The swipe is horizontal, and that is a deliberate difference from the web
 *
 * `Reveal.svelte` takes an upward swipe as well as a leftward one. Here an upward drag is how the
 * screen **scrolls**, and it has to keep being that: at 200% text scale the card is taller than
 * the viewport and scrolling is the accessibility contract `DESIGN.md` §11 sets. A gesture that
 * stole the scroll would make the largest-type reader unable to reach the bottom of a message. So
 * the reveal takes the reader's own left-swipe — the same gesture the reader screen uses to move a
 * card off the desk — and leaves the vertical axis alone.
 */
@Composable
private fun BoxScope.AdvanceAffordance(onAdvance: () -> Unit) {
    Box(
        Modifier
            .matchParentSize()
            .pointerInput(onAdvance) {
                var travelled = 0f
                val threshold = SWIPE_THRESHOLD.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f },
                    // Leftward: "away with this one, show me the next".
                    onDragEnd = { if (-travelled > threshold) onAdvance() },
                ) { _, delta -> travelled += delta }
            }
            .pressable(onClick = onAdvance)
            .semantics { contentDescription = RevealCopy.advance() },
    )
}

@Composable
private fun Stage(
    payload: RevealPayload,
    plan: RevealPlan,
    ceremony: RevealCeremony,
    position: Float,
    gather: Float,
    reduceMotion: Boolean,
    contentWidthMax: Dp,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = AvSpacing.Scale.xl.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val cardWidth = Modifier.widthIn(max = contentWidthMax)

        when {
            ceremony.phase.showsPile -> SealedPile(
                depth = payload.messages.size,
                holding = ceremony.phase == RevealPhase.HOLDING,
                breathMs = plan.heldPauseMs,
                reduceMotion = reduceMotion,
                modifier = cardWidth,
            )

            ceremony.phase.showsStack -> CardStack(
                messages = payload.messages,
                plan = plan,
                position = position,
                gather = gather,
                index = ceremony.index,
                // The stack stays composed through SETTLED and dissolves, rather than vanishing
                // the instant the gather ends. The gift becoming the thing you keep is one
                // continuous movement, not a cut.
                faded = ceremony.phase == RevealPhase.SETTLED,
                modifier = cardWidth,
            )
        }

        if (ceremony.isReading) AdvanceAffordance(onAdvance = { ceremony.advance() })
    }
}

/** Who wrote, in words. Then the one control on the screen. */
@Composable
private fun Sealed(
    payload: RevealPayload,
    soundOffered: Boolean,
    soundOn: Boolean,
    onOpen: () -> Unit,
    onToggleSound: () -> Unit,
) {
    val colours = palette()

    VaultText(
        text = RevealCopy.sealedLine(payload.namedContributors, payload.otherContributors),
        token = AvType.prose,
        colour = colours.inkMuted.c(),
        align = TextAlign.Center,
    )

    Gap(AvSpacing.Scale.xxl)

    Box(
        Modifier
            .heightIn(min = AvSpacing.Component.controlHeight.dp)
            // The accent appears essentially only during the ceremony (`DESIGN.md` §5).
            .border(1.dp, colours.accentEdge.c(), AvShapes.pill)
            .pressable(onClick = onOpen)
            .padding(
                horizontal = AvSpacing.Scale.xxxl.dp,
                vertical = AvSpacing.Scale.md.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        VaultText(RevealCopy.open(), AvType.uiLarge, colours.accent.c())
    }

    if (soundOffered) {
        Gap(AvSpacing.Scale.base)
        Box(
            Modifier
                .pressable(onClick = onToggleSound)
                .padding(
                    horizontal = AvSpacing.Scale.base.dp,
                    vertical = AvSpacing.Scale.xs.dp,
                ),
        ) {
            // Off by default, always. A reveal may be opened on a train (`DESIGN.md` §7).
            VaultText(RevealCopy.soundLabel(soundOn), AvType.uiSmall, colours.inkDim.c())
        }
    }
}

/**
 * The end of the ceremony.
 *
 * **Nothing is counted here, and nothing is offered either.** No "you received N messages", no
 * share prompt, no next step, no re-engagement hook (`DESIGN.md` §13). The only way onward is into
 * the reader's own vault, and it is phrased as somewhere to go rather than something to do.
 */
@Composable
private fun Settled(onOpenVault: (() -> Unit)?) {
    val colours = palette()

    VaultText(
        RevealCopy.settledTitle(),
        AvType.title,
        colours.ink.c(),
        align = TextAlign.Center,
    )
    Gap(AvSpacing.Scale.md)
    VaultText(
        RevealCopy.settledBody(),
        AvType.uiBase,
        colours.inkDim.c(),
        align = TextAlign.Center,
    )

    if (onOpenVault != null) {
        Gap(AvSpacing.Scale.xl)
        Box(
            Modifier
                .pressable(onClick = onOpenVault)
                .padding(AvSpacing.Scale.sm.dp),
        ) {
            VaultText(RevealCopy.openVault(), AvType.uiLarge, colours.accent.c())
        }
    }
}

/** "ANANYA · 14 MARCH" — the recipient's real name, never a pronoun (`PROMPTS.md` §5). */
private fun eyebrow(payload: RevealPayload): String {
    val date = payload.occasionDateLabel
    val line = if (date.isNullOrBlank()) {
        payload.recipientName
    } else {
        "${payload.recipientName} · $date"
    }
    return line.uppercase()
}

/**
 * How far a finger travels before it counts as "next".
 *
 * A gesture constant, not a design value: it is the same 40 the web uses, and it belongs to the
 * input layer rather than to `shared/design`, which authors nothing about touch slop.
 */
private val SWIPE_THRESHOLD = 40.dp
