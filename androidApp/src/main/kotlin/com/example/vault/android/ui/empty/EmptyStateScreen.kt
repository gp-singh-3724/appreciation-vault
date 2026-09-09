package com.example.vault.android.ui.empty

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.support.ActionRow
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultRule
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * **The most important screen in the app** (`DESIGN.md` §8.1), and the reason the vault is wide
 * (`FEATURES.md` §1.1).
 *
 * It is a *seeding* flow, not a shrug. The empty-box problem is not solved by explaining the
 * product; it is solved by getting something real into the vault in the next thirty seconds,
 * out of material the person already has on this phone. So the three routes are ordered by how
 * little each one asks: a photo (no writing at all), then a screenshot somebody already sent
 * them (still no writing — and it is *somebody else's words*, which are the ones that work),
 * then a line about something they did.
 *
 * The fourth route — writing for someone else — is the front door to the gift flow and is
 * deliberately quiet, below a rule, last. Leading with it would turn a screen about this
 * person's own empty vault into an ask.
 *
 * **That fourth route is drawn only when there is somewhere for it to go**, which is what
 * [onWriteForSomeoneElse] being null means. Collecting for somebody else is `FEATURES.md` §4.1's
 * organizer flow: it lives on the web and has no screen in this app, so a build that carries no
 * destination for it renders three routes and no rule. The alternative — the card drawn in full,
 * chevron and all, over a handler that does nothing — is the one thing this screen cannot afford
 * to be. It is the most important screen in the app and the fastest route to a non-empty vault;
 * a tap target that silently does nothing here reads as a broken app, and `DESIGN.md` §1.2 is
 * explicit that anything drawing attention to the container subtracts from the product. Rendered
 * is not the same as works.
 *
 * No illustration and no empty-state graphic (`DESIGN.md` §1): type and the user's own photos,
 * nothing else. No count of what is missing, no progress toward a full vault — a vault is not a
 * thing you complete.
 */
@Composable
fun EmptyStateScreen(
    onSeed: (AddKind) -> Unit,
    /** Null when this build has no destination for the gift flow; the row is then not drawn. */
    onWriteForSomeoneElse: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colours = palette()

    VaultScreen(
        modifier = modifier,
        // The gutter and the top and bottom insets are `VaultScreen`'s defaults, which are the
        // generated screen-padding tokens. A screen that restates them as numbers forks the
        // design system: editing the token would then move nothing here.
        //
        // Not a weighted spacer: this column is scrollable, so its maximum height is unbounded
        // and a weight would resolve to nothing. SpaceBetween distributes inside the resolved
        // height instead, which is the viewport when the content fits and the content when it
        // does not — the behaviour we actually want at 200% text scale.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.fillMaxWidth()) {
            VaultText(
                text = VaultCopy.EMPTY_EYEBROW.uppercase(),
                token = AvType.eyebrow,
                colour = colours.inkDim.c(),
            )

            Gap(AvSpacing.Scale.xxl)

            VaultText(
                text = VaultCopy.EMPTY_HEADLINE,
                token = AvType.title,
                colour = colours.ink.c(),
            )
            VaultText(
                text = VaultCopy.EMPTY_BODY,
                token = AvType.uiLarge,
                colour = colours.inkMuted.c(),
                modifier = Modifier.padding(top = AvSpacing.Scale.md.dp),
            )

            Gap(AvSpacing.Scale.xxl)

            Column(verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.base.dp)) {
                ActionRow(
                    icon = VaultIcon.PHOTO,
                    label = VaultCopy.EMPTY_PHOTO_LABEL,
                    sub = VaultCopy.EMPTY_PHOTO_SUB,
                    onClick = { onSeed(AddKind.PHOTO) },
                )
                ActionRow(
                    icon = VaultIcon.NOTE,
                    label = VaultCopy.EMPTY_SAVED_LABEL,
                    sub = VaultCopy.EMPTY_SAVED_SUB,
                    onClick = { onSeed(AddKind.SAVED_MESSAGE) },
                )
                ActionRow(
                    icon = VaultIcon.MILESTONE,
                    label = VaultCopy.EMPTY_MILESTONE_LABEL,
                    sub = VaultCopy.EMPTY_MILESTONE_SUB,
                    onClick = { onSeed(AddKind.MILESTONE) },
                )
            }
        }

        // The rule belongs to the row, not to the screen: it is there to separate this person's
        // own three routes from the one ask. With no row there is nothing to separate, so both
        // go together and the three seeding routes simply sit at the top of the screen.
        if (onWriteForSomeoneElse != null) {
            Column(Modifier.fillMaxWidth().padding(top = AvSpacing.Scale.xxl.dp)) {
                VaultRule()
                Gap(AvSpacing.Scale.lg)
                ActionRow(
                    icon = VaultIcon.SPEECH,
                    label = VaultCopy.EMPTY_WRITE_LABEL,
                    sub = VaultCopy.EMPTY_WRITE_SUB,
                    onClick = onWriteForSomeoneElse,
                    trailing = VaultIcon.CHEVRON_RIGHT,
                    trailingTint = colours.accent.c(),
                    filled = false,
                )
            }
        }
    }
}
