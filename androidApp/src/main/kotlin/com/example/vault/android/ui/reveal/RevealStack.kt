package com.example.vault.android.ui.reveal

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.vault.android.design.AvCardDefaults
import com.example.vault.android.design.AvShapes
import com.example.vault.android.ui.support.VaultCard
import com.example.vault.android.ui.support.VaultPhoto
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.messageToken
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * The pile, the stack, one card, and the stack seen side-on.
 *
 * Everything here is positioned by [RevealChoreography], which is pure and shares its numbers with
 * the web by value. Nothing in this file decides how far a card moves; it draws what it is told.
 */

/**
 * The pile, before anything is opened.
 *
 * `design/Main.dc.html` renders three cards, offset and slightly rotated, the two underneath
 * dimmed. They are **empty on purpose**: nothing is readable before the reader opens it, and there
 * is no illustration, no stock imagery and no decorative gradient standing in for one
 * (`DESIGN.md` §1, §13). What is on screen is a stack of cards and a sentence.
 *
 * It breathes. One very slow, very small opacity drift on the top card while the reader decides
 * whether to open it — no translation, nothing bouncy, and it stops the moment the seal breaks.
 * §6 forbids celebratory motion outside the reveal; this *is* the reveal, and it is the held pause
 * made visible. Suppressed entirely under Reduce Motion.
 */
@Composable
internal fun SealedPile(
    depth: Int,
    holding: Boolean,
    breathMs: Int,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val visible = depth.coerceIn(1, VISIBLE_STACK_DEPTH)
    val breathing = holding && breathMs > 0 && !reduceMotion

    val breath = if (breathing) {
        val transition = rememberInfiniteTransition(label = "pile")
        val value by transition.animateFloat(
            initialValue = 1f,
            targetValue = BREATH_FLOOR,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = breathMs),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "breath",
        )
        value
    } else {
        1f
    }

    Box(
        modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Deepest first, so the top card of the pile paints last and sits in front.
        for (cardDepth in visible - 1 downTo 0) {
            val transform = gatheredTransform(cardDepth)
            VaultCard(
                modifier = Modifier
                    .fillMaxWidth()
                    // Nothing is inside a silhouette, so a minimum here is a SHAPE rather than a
                    // content box — `DESIGN.md` §11 governs content-sized surfaces, and this is
                    // not one of them. It is the only size set anywhere in this feature.
                    .heightIn(min = SILHOUETTE_MIN_HEIGHT)
                    .cardTransform(
                        transform,
                        alphaOverride = if (cardDepth == 0) transform.alpha * breath else null,
                    )
                    .clearAndSetSemantics { },
                content = {},
            )
        }
    }
}

/**
 * The cards, positioned by the choreography.
 *
 * **Every card stays composed.** One removed the moment its opacity hits zero cannot cross-fade,
 * and the reduced variant *is* a cross-fade; one composed only when it becomes visible would pop
 * rather than rise. A [Box] stacks them in the same cell and takes the height of the tallest, so a
 * long message, a Devanagari message with its taller line boxes, and a reader at 200% text scaling
 * all grow the stack instead of overflowing a fixed box (`DESIGN.md` §11).
 *
 * Cards that are not being read are hidden from the accessibility tree, so a screen reader is only
 * ever offered the one message the reader is on — never a wall (§8.3).
 */
@Composable
internal fun CardStack(
    messages: List<RevealMessage>,
    plan: RevealPlan,
    position: Float,
    gather: Float,
    index: Int,
    faded: Boolean,
    modifier: Modifier = Modifier,
) {
    val transforms = stackTransforms(messages.size, position, gather, plan.crossFade)

    /*
     * The stack settling INTO the vault, not merely closing: as the cards gather back into a pile
     * the whole pile also sinks and draws back a little, which is what makes it read as being put
     * somewhere rather than tidied away (`DESIGN.md` §7 — "the gift becoming the thing you keep").
     * The reduced variant does none of it.
     */
    val settleShift = if (plan.crossFade) 0f else gather * GATHER_SINK_OFFSETS
    val settleScale = if (plan.crossFade) 1f else 1f - GATHER_SCALE_DROP * gather
    val stackFade by animateFloatAsState(
        targetValue = if (faded) 0f else 1f,
        // The dissolve lasts as long as the settle spring itself does, off the token rather than
        // out of a typed number.
        animationSpec = tween(if (plan.crossFade) plan.crossFadeMs else plan.settle.settleMs),
        label = "stack",
    )

    Box(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = settleShift * AvSpacing.Component.stackOffsetY.dp.toPx()
                scaleX = settleScale
                scaleY = settleScale
                alpha = stackFade
                transformOrigin = TransformOrigin(0.5f, GATHER_ORIGIN_Y)
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        // Emitted deepest first so the card being read paints last, in front of the pile.
        for (card in messages.indices.reversed()) {
            val transform = transforms[card]
            val alpha = if (plan.crossFade) {
                // Reduce Motion: the card does not travel, it cross-fades in place. This is the
                // substitute `motion.json` authors, and the beat between cards is preserved so the
                // reveal still has a rhythm.
                animateFloatAsState(
                    targetValue = transform.alpha,
                    animationSpec = tween(plan.crossFadeMs),
                    label = "card",
                ).value
            } else {
                transform.alpha
            }

            RevealCard(
                message = messages[card],
                current = card == index,
                modifier = Modifier
                    .fillMaxWidth()
                    .cardTransform(transform, alphaOverride = alpha),
            )
        }
    }
}

/** One message, as an object with edges and weight. */
@Composable
internal fun RevealCard(
    message: RevealMessage,
    current: Boolean,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    val author = message.authorName ?: RevealCopy.someone()

    /*
     * One description for the whole card, in the order it is read. A screen reader gets the
     * message and then who wrote it; it never gets a position, because there is no position to say
     * and §13 forbids inventing one.
     */
    val spoken = buildString {
        message.whatHappened.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        message.whyItMattered.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        message.photo?.let { append(it.description).append(' ') }
        append(RevealCopy.attribution(author))
        message.dateLabel?.let { append(". ").append(it) }
    }.trim()

    VaultCard(
        modifier = if (current) {
            modifier.semantics(mergeDescendants = true) { contentDescription = spoken }
        } else {
            modifier.clearAndSetSemantics { }
        },
    ) {
        message.photo?.let { VaultPhoto(it) }

        Column(Modifier.padding(AvCardDefaults.textPadding)) {
            // The face is chosen by the script the MESSAGE is in, never by the UI locale
            // (`DESIGN.md` §4.1): a Hindi message inside an English UI must not fall through to a
            // system font mid-message.
            val token = messageToken(message.bodyLang)

            message.whatHappened.takeIf { it.isNotBlank() }?.let {
                VaultText(it, token, colours.ink.c())
            }
            message.whyItMattered.takeIf { it.isNotBlank() }?.let {
                VaultText(
                    it,
                    token,
                    colours.ink.c(),
                    Modifier.padding(top = AvSpacing.Scale.md.dp),
                )
            }

            Column(Modifier.padding(top = AvSpacing.Component.attributionGapY.dp)) {
                VaultText(RevealCopy.attribution(author), AvType.uiBase, colours.inkMuted.c())
                message.dateLabel?.let {
                    VaultText(
                        it,
                        AvType.uiSmall,
                        colours.inkDim.c(),
                        Modifier.padding(top = AvSpacing.Scale.xxs.dp),
                    )
                }
            }
        }
    }
}

/**
 * The stack, seen side-on.
 *
 * `DESIGN.md` §7 — *"Progress is a physical stack, not a progress bar. You can see how much is
 * left because you can see the cards."* These marks are the **edges** of those cards: one per
 * card, the ones already read standing a little taller and warmer, the ones still to come lying
 * low.
 *
 * **This is not a progress bar and not a counter**, and the difference is not cosmetic — §13 is a
 * constitution and forbids both. So there is no track, no fill, no percentage, and no number
 * anywhere on this screen. `design/Main.dc.html` carries a `"1 of 6"` line under these marks; it
 * is deliberately not built, on this platform and on the web.
 *
 * Past a dozen the marks become a *window* on the pile rather than a tally, so the row still reads
 * as a stack and never as a count to get through. The two ends dissolve, which is how the drawing
 * says "the pile continues past this" without saying how far.
 */
@Composable
internal fun StackEdges(count: Int, index: Int, modifier: Modifier = Modifier) {
    val colours = palette()
    val windowed = count > MAX_EDGES
    val visible = minOf(count, MAX_EDGES)
    val start = if (windowed) (index - MAX_EDGES / 2).coerceIn(0, count - MAX_EDGES) else 0

    Row(
        modifier
            .heightIn(min = AvSpacing.Scale.md.dp)
            // Decorative. The card itself carries the message; a row of ticks read aloud is noise.
            .clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Component.markGap.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (offset in 0 until visible) {
            val card = start + offset
            val read = card <= index
            val dissolving = windowed && (offset == 0 || offset == visible - 1)
            Box(
                Modifier
                    .size(
                        width = AvSpacing.Component.markWidth.dp,
                        height = if (read) AvSpacing.Scale.md.dp else AvSpacing.Scale.base.dp,
                    )
                    .graphicsLayer { if (dissolving) alpha = EDGE_DISSOLVE_ALPHA }
                    // The accent appears essentially only during the ceremony (`DESIGN.md` §5).
                    .background(
                        if (read) colours.accent.c() else colours.markIdle.c(),
                        AvShapes.mark,
                    ),
            )
        }
    }
}

/**
 * A [CardTransform], applied.
 *
 * The lift is a share of the card's **own height**, which is why it is resolved inside
 * `graphicsLayer`'s lambda where `size` is known: cards are content-sized from the first commit
 * (`DESIGN.md` §11), so there is no fixed height to compute a pixel offset from. The depth offset
 * is a multiple of `AvSpacing.Component.stackOffsetY`, so the spacing token still owns the number.
 */
private fun Modifier.cardTransform(
    transform: CardTransform,
    alphaOverride: Float? = null,
): Modifier = graphicsLayer {
    translationY = transform.liftFraction * size.height +
        transform.stackOffsets * AvSpacing.Component.stackOffsetY.dp.toPx()
    rotationZ = transform.rotationDeg
    scaleX = transform.scale
    scaleY = transform.scale
    alpha = alphaOverride ?: transform.alpha
    transformOrigin = TransformOrigin(0.5f, CARD_ORIGIN_Y)
}

/** The pile's silhouettes hold no content. A shape, not a content box — see [SealedPile]. */
private val SILHOUETTE_MIN_HEIGHT: Dp = (AvSpacing.Scale.xxxl * 5).dp

/** Cards rotate about a point near their top edge, the way a hand-held stack pivots. */
private const val CARD_ORIGIN_Y = 0.15f
private const val GATHER_ORIGIN_Y = 0.2f

/** The held pause, made visible: a fifth of a step of opacity, and nothing else. */
private const val BREATH_FLOOR = 0.82f

/** How far the whole pile sinks as it is put away, in stack offsets. */
private const val GATHER_SINK_OFFSETS = 3f
private const val GATHER_SCALE_DROP = 0.05f

/** Beyond this the row stops reading as the edge of a pile and starts reading as a bar to fill. */
private const val MAX_EDGES = 12

private const val EDGE_DISSOLVE_ALPHA = 0.35f
