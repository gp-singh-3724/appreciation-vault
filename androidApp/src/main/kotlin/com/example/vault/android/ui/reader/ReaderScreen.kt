package com.example.vault.android.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.vault.android.design.AvCardDefaults
import com.example.vault.android.design.AvShapes
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.ReaderCard
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.IconTapTarget
import com.example.vault.android.ui.support.PhotoDecoder
import com.example.vault.android.ui.support.VaultCard
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultPhoto
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.advanceSpring
import com.example.vault.android.ui.support.backAction
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.cardMaxWidth
import com.example.vault.android.ui.support.compose
import com.example.vault.android.ui.support.messageToken
import com.example.vault.android.ui.support.minimumTouchTarget
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.android.ui.support.reducedCrossFadeMs
import com.example.vault.android.ui.support.rememberReducedMotion
import com.example.vault.android.ui.support.settleSpring
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.SurfacingOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One message at a time. Never a scrolling wall.
 *
 * `DESIGN.md` §8.3 and §13: a wall of praise reads as noise and invites dismissal, and a feed is
 * forbidden outright. So exactly one card exists on this screen, and the way to the next one is
 * a deliberate act — a swipe or an arrow — not a scroll.
 *
 * Two things this screen refuses to do:
 *
 * - **No affordance chrome on the card** (`DESIGN.md` §3). The arrows and the marks live below
 *   it, on the ground. Nothing is tappable inside the object itself, so the card stays a thing
 *   that was written rather than a piece of interface.
 * - **No counter.** The artboard's `"1 of 6"` is a canvas placeholder; what ships is the stack
 *   of marks and, for TalkBack, position spelled in words.
 *
 * ### Why the author's controls are reachable from here
 *
 * A card can be wrong. An ex, someone who turned out to be cruel, a dead parent's words on a day
 * the owner cannot take them: `IDEA.md` §6.2 is explicit that the difference between the best
 * thing this app does and a cruelty is *whether the owner chose it*, and a choice that can only be
 * made two screens away, from a directory, by remembering a name, is not offered at the moment it
 * is needed. So the reader carries one quiet route to the controls for whoever wrote the card on
 * screen — **on the ground, below the card, never on it**, which is the same §3 rule the arrows
 * and the marks obey. The card stays a letter; the desk it is lying on is interface.
 *
 * It is drawn only when there is a person to route to and a shell to take the tap
 * ([onOpenAuthorControls] is nullable for the same reason `onWriteForSomeoneElse` is), and never
 * for the owner's own material — there is nothing to decide about yourself.
 *
 * ### Three faces, and [thread] is nullable for the same reason `VaultLoad` has three values
 *
 * A null [thread] is *"the host has not answered this arrival yet"*; a thread with no cards is
 * *"the host looked and there is nothing"*. Only the second is [ReaderEnd]. Collapsing them is
 * the cold-start bug from `VaultScreens.Home` in its second home: serving one item is a local
 * query and a photo decode, not a free call, and this screen used to render *"That is all of
 * them."* into that gap — a definitive sentence about a vault nothing had read, said to somebody
 * who has just asked to be shown something. Worse on a second arrival, where `VaultContent.thread`
 * still holds the **previous** card until the new one lands, so the reader answered a fresh
 * request with the message it had already shown.
 */
@Composable
fun ReaderScreen(
    thread: ReaderThread?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSurfacingOutcome: (ItemId, SurfacingOutcome) -> Unit = { _, _ -> },
    /** Null when nothing in this composition can take the tap anywhere. The row is then not drawn. */
    onOpenAuthorControls: ((PersonId) -> Unit)? = null,
) {
    val colours = palette()
    // Nothing has answered yet. NOT the end of the thread — see [ReaderWaiting].
    if (thread == null) {
        ReaderWaiting(onBack = onBack, modifier = modifier)
        return
    }
    val cards = thread.cards
    if (cards.isEmpty()) {
        ReaderEnd(thread = thread, onBack = onBack, modifier = modifier)
        return
    }

    var index by rememberSaveable(thread.title, cards.size) { mutableIntStateOf(0) }
    val bounded = index.coerceIn(0, cards.lastIndex)
    val card = cards[bounded]

    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val density = LocalDensity.current

    // IDs only. FEATURES.md §3: a SurfacingEvent carries an item id and never any content, not
    // even here.
    LaunchedEffect(card.itemId) { onSurfacingOutcome(card.itemId, SurfacingOutcome.SHOWN) }

    // The neighbours' photographs, decoded at card width before they are asked for — and ONLY
    // the neighbours. The card on screen decodes itself inside `VaultPhoto`; everything further
    // away stays on disk. This is the whole of the memory story for a long thread: three
    // bitmaps at card width, never twenty at full resolution.
    val cardWidthPx = with(density) { AvSpacing.Component.cardWidth.dp.roundToPx() }
    LaunchedEffect(bounded, cards) {
        for (neighbour in listOf(bounded + 1, bounded - 1)) {
            val path = cards.getOrNull(neighbour)?.photo?.localPath ?: continue
            PhotoDecoder.warm(path, cardWidthPx)
        }
    }

    fun move(delta: Int) {
        val next = bounded + delta
        if (next !in cards.indices) return
        scope.launch {
            // One card's width plus the gutter beside it: the distance that takes this card off
            // the desk and brings the next one onto it. Both are generated tokens, so the
            // movement stays tied to the object being moved rather than to a typed number.
            val advance = AvSpacing.Component.cardWidth.dp + AvSpacing.Component.cardGutterX.dp
            val travel = with(density) { advance.toPx() } * delta
            if (reducedMotion) {
                // Still an occasion: a cross-fade with held timing, not a disabled feature.
                fade.animateTo(0f, androidx.compose.animation.core.tween(reducedCrossFadeMs))
                index = next
                onSurfacingOutcome(card.itemId, SurfacingOutcome.NEXT)
                delay(reducedCrossFadeMs.toLong() / 2)
                fade.animateTo(1f, androidx.compose.animation.core.tween(reducedCrossFadeMs))
            } else {
                // The card is moved off like paper, then the next one arrives and settles.
                offsetX.animateTo(-travel, advanceSpring.compose<Float>())
                index = next
                onSurfacingOutcome(card.itemId, SurfacingOutcome.NEXT)
                offsetX.snapTo(travel * 0.42f)
                offsetX.animateTo(0f, settleSpring.compose<Float>())
            }
        }
    }

    VaultScreen(
        modifier = modifier,
        horizontalPadding = AvSpacing.Scale.xxl.dp,
        topPadding = AvSpacing.Component.screenPaddingTop.dp,
        // The bottom inset is `VaultScreen`'s default, i.e. the generated token.
        verticalArrangement = Arrangement.SpaceBetween,
    ) { contentWidth ->

        VaultTopBar(
            eyebrow = thread.title,
            leading = backAction(onBack),
        )

        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = AvSpacing.Scale.xxl.dp),
            contentAlignment = Alignment.Center,
        ) {
            MessageCard(
                card = card,
                position = VaultCopy.position(bounded, cards.size),
                modifier = Modifier
                    .widthIn(max = cardMaxWidth(contentWidth))
                    .graphicsLayer {
                        translationX = offsetX.value
                        // A card being moved leans very slightly. Paper does; screens do not.
                        rotationZ = (offsetX.value / 900f).coerceIn(-2.5f, 2.5f)
                    }
                    .alpha(fade.value)
                    .pointerInput(bounded, reducedMotion) {
                        if (reducedMotion) return@pointerInput
                        val threshold = size.width * 0.22f
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val travelled = offsetX.value
                                when {
                                    travelled < -threshold && bounded < cards.lastIndex -> move(1)
                                    travelled > threshold && bounded > 0 -> move(-1)
                                    else -> scope.launch {
                                        offsetX.animateTo(0f, settleSpring.compose<Float>())
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch { offsetX.animateTo(0f, settleSpring.compose<Float>()) }
                            },
                        ) { _, dragAmount ->
                            scope.launch { offsetX.snapTo(offsetX.value + dragAmount) }
                        }
                    },
            )
        }

        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AvSpacing.Scale.lg.dp),
            ) {
                IconTapTarget(
                    icon = VaultIcon.CHEVRON_LEFT,
                    contentDescription = VaultCopy.READER_PREVIOUS,
                    onClick = { move(-1) },
                    enabled = bounded > 0,
                    tint = if (bounded > 0) colours.inkMuted.c() else colours.markIdle.c(),
                )
                MarkStack(total = cards.size, position = bounded)
                IconTapTarget(
                    icon = VaultIcon.CHEVRON_RIGHT,
                    contentDescription = VaultCopy.READER_NEXT,
                    onClick = { move(1) },
                    enabled = bounded < cards.lastIndex,
                    tint = if (bounded < cards.lastIndex) {
                        colours.inkMuted.c()
                    } else {
                        colours.markIdle.c()
                    },
                )
            }

            if (thread.fromPerson != null) {
                Gap(AvSpacing.Scale.xl)
                VaultText(
                    text = VaultCopy.fromPerson(cards.size, thread.fromPerson),
                    token = AvType.uiSmall,
                    colour = colours.inkDim.c(),
                    align = TextAlign.Center,
                )
            }

            // The ground's one route out, and the only thing on this screen that is about the
            // person rather than the words. Keyed to the card on screen, so in a mixed thread it
            // follows whoever is being read.
            val author = card.authorPersonId?.takeUnless { card.authoredByOwner }
            if (author != null && onOpenAuthorControls != null) {
                Gap(AvSpacing.Scale.xl)
                VaultText(
                    text = VaultCopy.READER_AUTHOR_CONTROLS,
                    token = AvType.uiSmall,
                    colour = colours.accent.c(),
                    align = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = minimumTouchTarget)
                        .pressable(onClick = { onOpenAuthorControls(author) })
                        .semantics { contentDescription = VaultCopy.READER_AUTHOR_CONTROLS }
                        .padding(vertical = AvSpacing.Scale.base.dp),
                )
            }
        }
    }
}

/**
 * The card. Photo, the words, then who wrote them and when.
 *
 * Content-sized in both axes and every text style scales, so at 200% the card is a tall card and
 * the screen scrolls. `DESIGN.md` §11: a fixed-height card with scaled text overflows, and
 * retrofitting content sizing means rewriting every layout.
 */
@Composable
private fun MessageCard(
    card: ReaderCard,
    position: String,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    val body = card.body
    val attribution = card.attribution
        ?: if (card.authoredByOwner) VaultCopy.READER_OWN_WORDS else null
    val dateLabel = VaultCopy.occurredLabel(card.occurredOn)

    val spoken = buildString {
        body?.whatHappened?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        body?.whyItMattered?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        card.photo?.let { append(it.description).append(' ') }
        attribution?.let { append("Written by ").append(it).append(". ") }
        dateLabel?.let { append(it) }
    }.trim()

    VaultCard(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = spoken
            stateDescription = position
        },
    ) {
        card.photo?.let { photo ->
            VaultPhoto(photo)
        }

        // The artboards' 22 / 22 / 22 / 20, from the design package rather than re-derived here.
        Column(Modifier.padding(AvCardDefaults.textPadding)) {
            val token = messageToken(card.bodyLang)

            body?.whatHappened?.takeIf { it.isNotBlank() }?.let {
                VaultText(it, token, colours.ink.c())
            }
            body?.whyItMattered?.takeIf { it.isNotBlank() }?.let {
                VaultText(
                    it,
                    token,
                    colours.ink.c(),
                    Modifier.padding(top = AvSpacing.Scale.md.dp),
                )
            }

            if (attribution != null || dateLabel != null) {
                Column(Modifier.padding(top = AvSpacing.Component.attributionGapY.dp)) {
                    if (attribution != null) {
                        VaultText("—— $attribution", AvType.uiBase, colours.inkMuted.c())
                    }
                    if (dateLabel != null) {
                        VaultText(
                            dateLabel,
                            AvType.uiSmall,
                            colours.inkDim.c(),
                            Modifier.padding(top = AvSpacing.Scale.xxs.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Progress as a physical stack, not a bar and not a number (`DESIGN.md` §7).
 *
 * One mark per card, read and unread, exactly as `design/Main.dc.html` draws it. Past about a
 * dozen the marks stop being one-per-card and become a proportional stack, because thirty
 * hairlines is a barcode; it still says "you are near the start" without ever saying "thirty".
 */
@Composable
private fun MarkStack(total: Int, position: Int) {
    val colours = palette()
    val visible = if (total <= MAX_MARKS) total else MAX_MARKS
    val active = if (total <= MAX_MARKS) {
        position
    } else {
        ((position.toFloat() / (total - 1).coerceAtLeast(1)) * (visible - 1)).toInt()
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Component.markGap.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier
            .heightIn(min = AvSpacing.Scale.md.dp)
            // The stack is decorative. Position is announced on the card itself as a state
            // description, so repeating it here would make TalkBack say it twice.
            .clearAndSetSemantics { },
    ) {
        repeat(visible) { mark ->
            val read = mark <= active
            Box(
                Modifier
                    .size(
                        width = AvSpacing.Component.markWidth.dp,
                        height = if (read) AvSpacing.Scale.md.dp else AvSpacing.Scale.base.dp,
                    )
                    .background(
                        if (read) colours.accent.c() else colours.markIdle.c(),
                        AvShapes.mark,
                    ),
            )
        }
    }
}

private const val MAX_MARKS = 12

/**
 * The face of the reader before the host has answered.
 *
 * The ground and the way back, and not one word. It is the vault's own quiet ground
 * with a back affordance: the same reasoning — `DESIGN.md` §13 leaves this app no progress chrome,
 * and any sentence at all here would be a claim about a request nothing has finished — plus the
 * one thing the vault's own quiet ground does not need, which is a way out. A screen that says
 * nothing must still be leaveable by tapping, not only by the system gesture.
 *
 * No eyebrow either: the title belongs to the thread being served, and the only title available
 * while waiting is the one from the *last* thread. Saying the previous person's name over an
 * empty screen is worse than saying nothing.
 */
@Composable
private fun ReaderWaiting(onBack: () -> Unit, modifier: Modifier = Modifier) {
    VaultScreen(modifier = modifier, verticalArrangement = Arrangement.Top) {
        VaultTopBar(eyebrow = null, leading = backAction(onBack))
    }
}

/** The end of a thread. No confetti, no "well done" — `DESIGN.md` §6 and §13. */
@Composable
private fun ReaderEnd(
    thread: ReaderThread,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    VaultScreen(modifier = modifier, verticalArrangement = Arrangement.SpaceBetween) {
        VaultTopBar(eyebrow = thread.title, leading = backAction(onBack))
        Column(
            Modifier.fillMaxWidth().padding(vertical = AvSpacing.Scale.xxxl.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VaultText(
                VaultCopy.READER_END,
                AvType.title,
                colours.ink.c(),
                align = TextAlign.Center,
            )
            Gap(AvSpacing.Scale.md)
            VaultText(
                VaultCopy.READER_END_SUB,
                AvType.uiBase,
                colours.inkMuted.c(),
                align = TextAlign.Center,
            )
        }
        Gap(AvSpacing.Scale.base)
    }
}
