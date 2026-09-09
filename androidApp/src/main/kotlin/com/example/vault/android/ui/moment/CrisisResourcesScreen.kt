package com.example.vault.android.ui.moment

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.vault.android.design.AvShapes
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.CrisisResource
import com.example.vault.android.ui.model.CrisisText
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultIconGlyph
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.closeAction
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * Who to call (`IDEA.md` §6.1 — duty of care).
 *
 * The design brief for this screen is *unalarming*. It is the same warm ground, the same ink and
 * the same type as everywhere else: no red, no siren iconography, no "ARE YOU IN CRISIS?"
 * headline. Somebody who is barely holding on should be able to open this without being told
 * what they are.
 *
 * It is also **one tap from the moment-of-need screen**, and one tap from here to a ringing
 * phone. Two taps total, from a person who may have very little left.
 *
 * Nothing about opening this is recorded, surfaced or synced, and the footnote says so — because
 * the fear that it *is* recorded is a real reason people do not tap.
 */
@Composable
fun CrisisResourcesScreen(
    resources: List<CrisisResource>,
    onUse: (CrisisResource) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    text: CrisisText = CrisisText(),
) {
    val colours = palette()

    VaultScreen(
        // Gutter and insets: `VaultScreen`'s defaults, i.e. the generated screen-padding tokens.
        modifier = modifier,
        verticalArrangement = Arrangement.Top,
    ) {
        VaultTopBar(eyebrow = text.title, leading = closeAction(onClose))

        Gap(AvSpacing.Scale.xl)

        VaultText(
            text = text.intro,
            token = AvType.prose,
            colour = colours.ink.c(),
        )

        Gap(AvSpacing.Scale.md)

        // The line that stops people ruling themselves out, which is the largest single failure
        // of screens like this one.
        VaultText(
            text = text.reassurance,
            token = AvType.prose,
            colour = colours.inkMuted.c(),
        )

        Gap(AvSpacing.Scale.xl)

        Column(verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.base.dp)) {
            resources.forEach { resource ->
                CrisisRow(resource = resource, onUse = { onUse(resource) })
            }
        }

        Gap(AvSpacing.Scale.xl)

        // The emergency number is a closing sentence, never a row and never first. Leading with
        // it treats somebody looking for a conversation as an incident.
        text.emergencySentence?.let { sentence ->
            VaultText(sentence, AvType.uiBase, colours.inkMuted.c())
            Gap(AvSpacing.Scale.md)
        }

        VaultText(
            text = text.privacyNote,
            token = AvType.uiSmall,
            colour = colours.inkDim.c(),
        )
    }
}

@Composable
private fun CrisisRow(resource: CrisisResource, onUse: () -> Unit) {
    val colours = palette()
    val verb = when {
        resource.dial != null -> VaultCopy.CRISIS_CALL
        resource.sms != null -> VaultCopy.CRISIS_TEXT
        else -> VaultCopy.CRISIS_OPEN
    }
    val icon = when {
        resource.dial != null -> VaultIcon.PHONE
        resource.sms != null -> VaultIcon.SPEECH
        else -> VaultIcon.LINK
    }
    // What the row *says*, which is not what the dialer is handed. A `tel:` payload is a digit
    // run; a person reading it — or hearing TalkBack read it — needs it grouped. `reachDisplay`
    // carries the authored form when there is one; a short code or a URL needs none.
    val reach = resource.reachDisplay?.takeIf { it.isNotBlank() }
        ?: resource.dial ?: resource.sms ?: resource.url.orEmpty()

    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, colours.edgeSubtle.c(), AvShapes.row)
            .pressable(onClick = onUse)
            .semantics(mergeDescendants = true) {
                contentDescription =
                    "$verb ${resource.name}, $reach. ${resource.description} " +
                        resource.availability
            }
            .heightIn(min = AvSpacing.Component.rowMinHeight.dp)
            .padding(
                horizontal = AvSpacing.Component.rowPaddingX.dp,
                vertical = AvSpacing.Component.rowPaddingY.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Scale.md.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VaultIconGlyph(icon = icon, tint = colours.accent.c())
        Column(Modifier.weight(1f)) {
            VaultText(resource.name, AvType.uiLarge, colours.ink.c())
            VaultText(
                resource.description,
                AvType.uiSmall,
                colours.inkDim.c(),
                Modifier.padding(top = AvSpacing.Scale.xxs.dp),
            )
            VaultText(
                "$verb $reach · ${resource.availability}",
                AvType.uiSmall,
                colours.inkMuted.c(),
                Modifier.padding(top = AvSpacing.Scale.sm.dp),
            )
        }
    }
}
