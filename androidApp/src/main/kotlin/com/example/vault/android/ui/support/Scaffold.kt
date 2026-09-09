package com.example.vault.android.ui.support

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * Every screen's outer frame.
 *
 * The scroll is the accessibility contract, not a layout convenience. At 200% text scale a
 * screen that fits on a Pixel at 100% does not fit any more, and the choice is between scrolling
 * and clipping. `DESIGN.md` §11 forbids clipping, so: the column is scrollable *and* carries a
 * minimum height of the viewport, which makes it centre when it fits and scroll when it does
 * not. Nothing here has a fixed height.
 *
 * Note what this is not: a scrollable screen is not a feed. There is one card on the reader, and
 * scrolling it is how a large-print reader gets to the bottom of that one card.
 */
@Composable
fun VaultScreen(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = AvSpacing.Component.screenPaddingX.dp,
    topPadding: Dp = AvSpacing.Component.screenPaddingTop.dp,
    bottomPadding: Dp = AvSpacing.Component.screenPaddingBottom.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.(maxContentWidth: Dp) -> Unit,
) {
    val colours = palette()
    Box(
        modifier
            .fillMaxSize()
            .background(colours.ground.c()),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .imePadding(),
        ) {
            val viewport = maxHeight
            val contentWidth = maxWidth - horizontalPadding * 2
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewport)
                    .padding(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = topPadding,
                        bottom = bottomPadding,
                    ),
                verticalArrangement = verticalArrangement,
                horizontalAlignment = Alignment.Start,
            ) {
                content(contentWidth)
            }
        }
    }
}

/** One of the small icon affordances that sit in a screen's top row. */
class TopBarAction(
    val icon: VaultIcon,
    val contentDescription: String,
    val onClick: () -> Unit,
)

/**
 * The top row from the artboards: a back or close affordance, an eyebrow, and whatever the
 * screen needs on the right. It is a row of type and line, not a bar — no fill, no shadow, no
 * divider.
 */
@Composable
fun VaultTopBar(
    eyebrow: String?,
    modifier: Modifier = Modifier,
    leading: TopBarAction? = null,
    trailing: List<TopBarAction> = emptyList(),
) {
    val colours = palette()
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = minimumTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            IconTapTarget(
                icon = leading.icon,
                contentDescription = leading.contentDescription,
                onClick = leading.onClick,
                tint = colours.inkMuted.c(),
            )
        } else {
            Spacer(Modifier.width(minimumTouchTarget))
        }

        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (eyebrow != null) {
                VaultText(
                    text = eyebrow.uppercase(),
                    token = AvType.eyebrow,
                    colour = colours.inkDim.c(),
                )
            }
        }

        if (trailing.isEmpty()) {
            Spacer(Modifier.width(minimumTouchTarget))
        } else {
            trailing.forEach { action ->
                IconTapTarget(
                    icon = action.icon,
                    contentDescription = action.contentDescription,
                    onClick = action.onClick,
                    tint = colours.inkMuted.c(),
                )
            }
        }
    }
}

/** The close affordance used by every sheet-like screen. */
fun closeAction(onClose: () -> Unit): TopBarAction =
    TopBarAction(VaultIcon.CLOSE, "Close", onClose)

/** The back affordance. The system back gesture is honoured separately (`DESIGN.md` §2). */
fun backAction(onBack: () -> Unit): TopBarAction =
    TopBarAction(VaultIcon.CHEVRON_LEFT, VaultCopy.READER_BACK, onBack)
