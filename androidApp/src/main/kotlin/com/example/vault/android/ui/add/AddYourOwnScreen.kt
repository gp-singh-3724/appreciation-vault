package com.example.vault.android.ui.add

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.support.ActionRow
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.closeAction
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * Four types, one flow (`DESIGN.md` §8.5, `design/AddYourOwn.dc.html`).
 *
 * The four are not four features; they are four ways into the same [ComposeItemScreen], which is
 * why the object model has one `Item` with a `type` rather than four tables (`FEATURES.md` §2,
 * P1).
 *
 * The footnote is the important part of this screen and it is doing real work. `FEATURES.md`
 * §1.1's stated risk of a wide vault is the owner's own material crowding out the words that
 * actually land. The product's answer is a hard tier in `SurfacingEngine`, and this line tells
 * the owner that up front — so adding their own things never feels like diluting the vault.
 */
@Composable
fun AddYourOwnScreen(
    onChoose: (AddKind) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = palette()

    VaultScreen(
        modifier = modifier,
        // Gutter and insets: `VaultScreen`'s defaults, i.e. the generated screen-padding tokens.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.fillMaxWidth()) {
            VaultTopBar(eyebrow = VaultCopy.ADD_EYEBROW, leading = closeAction(onClose))

            Gap(AvSpacing.Scale.xxl)

            Column(verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.base.dp)) {
                ActionRow(
                    icon = VaultIcon.PHOTO,
                    label = VaultCopy.ADD_PHOTO_LABEL,
                    sub = VaultCopy.ADD_PHOTO_SUB,
                    onClick = { onChoose(AddKind.PHOTO) },
                )
                ActionRow(
                    icon = VaultIcon.SAVED_MESSAGE,
                    label = VaultCopy.ADD_SAVED_LABEL,
                    sub = VaultCopy.ADD_SAVED_SUB,
                    onClick = { onChoose(AddKind.SAVED_MESSAGE) },
                )
                ActionRow(
                    icon = VaultIcon.NOTE,
                    label = VaultCopy.ADD_NOTE_LABEL,
                    sub = VaultCopy.ADD_NOTE_SUB,
                    onClick = { onChoose(AddKind.NOTE) },
                )
                ActionRow(
                    icon = VaultIcon.MILESTONE,
                    label = VaultCopy.ADD_MILESTONE_LABEL,
                    sub = VaultCopy.ADD_MILESTONE_SUB,
                    onClick = { onChoose(AddKind.MILESTONE) },
                )
            }
        }

        VaultText(
            text = VaultCopy.ADD_FOOTNOTE,
            token = AvType.uiSmall,
            colour = colours.inkDim.c(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
