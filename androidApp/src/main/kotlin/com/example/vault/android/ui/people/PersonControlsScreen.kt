package com.example.vault.android.ui.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.PersonRow
import com.example.vault.android.ui.support.ActionRow
import com.example.vault.android.ui.support.ChoiceRow
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.ToggleRow
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultRule
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.android.ui.support.backAction
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.Visibility

/**
 * What the owner may decide about one contributor (`FEATURES.md` §4.3, `IDEA.md` §6.2).
 *
 * This screen is the difference between the best thing this app does and a cruelty. A message
 * from someone who has since died, or someone who became abusive, arriving unannounced on a
 * Tuesday, is either the most valuable moment in the product or an ambush — **decided entirely
 * by whether the owner chose it.** So the choice is explicit, per person, reversible, and made
 * before anything is ever surfaced.
 *
 * Two controls, deliberately separate, because they are two different questions:
 *
 * - **Where their words sit** — the owner's `visibility` column: normal, archived, hidden. All
 *   three are live rows. None is a tombstone (`TECH.md` §5.2): nothing is deleted, everything
 *   stays exportable, and the lead paragraph promises exactly that.
 * - **Whether their words may arrive unasked** —
 *   `Relationship.surfaceable_unprompted_default`. A person can be entirely present in the vault
 *   and still never allowed to appear on their own. That combination is the common one after a
 *   death, and collapsing the two controls into one would make it unexpressible.
 *
 * A blocked person has no controls at all. `SurfacingEngine` treats blocked as a hard gate no
 * setting can outvote, so offering switches here would be offering a lie.
 */
@Composable
fun PersonControlsScreen(
    person: PersonRow,
    onSetVisibility: (PersonId, Visibility) -> Unit,
    onSetSurfaceable: (PersonId, Boolean) -> Unit,
    onReadTheirWords: (PersonId) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    val blocked = person.state == RelationshipState.BLOCKED

    // Gutter and insets: `VaultScreen`'s defaults, i.e. the generated screen-padding tokens.
    VaultScreen(modifier = modifier) {
        VaultTopBar(eyebrow = person.displayName, leading = backAction(onBack))

        Gap(AvSpacing.Scale.xl)

        if (blocked) {
            VaultText(VaultCopy.PERSON_BLOCKED_NOTE, AvType.prose, colours.inkMuted.c())
            return@VaultScreen
        }

        VaultText(VaultCopy.PEOPLE_LEAD, AvType.uiBase, colours.inkMuted.c())

        Gap(AvSpacing.Scale.xl)

        ActionRow(
            icon = VaultIcon.CHEVRON_RIGHT,
            label = VaultCopy.PERSON_READ,
            sub = null,
            onClick = { onReadTheirWords(person.personId) },
            filled = false,
        )

        Gap(AvSpacing.Scale.base)
        VaultRule()
        Gap(AvSpacing.Scale.xl)

        VaultText(VaultCopy.PERSON_PLACEMENT_TITLE, AvType.uiLarge, colours.ink.c())
        Gap(AvSpacing.Scale.md)

        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.base.dp),
        ) {
            ChoiceRow(
                label = VaultCopy.PERSON_PLACEMENT_NORMAL,
                sub = VaultCopy.PERSON_PLACEMENT_NORMAL_SUB,
                selected = person.visibility == Visibility.NORMAL,
                onSelect = { onSetVisibility(person.personId, Visibility.NORMAL) },
            )
            ChoiceRow(
                label = VaultCopy.PERSON_PLACEMENT_ARCHIVED,
                sub = VaultCopy.PERSON_PLACEMENT_ARCHIVED_SUB,
                selected = person.visibility == Visibility.ARCHIVED,
                onSelect = { onSetVisibility(person.personId, Visibility.ARCHIVED) },
            )
            ChoiceRow(
                label = VaultCopy.PERSON_PLACEMENT_HIDDEN,
                sub = VaultCopy.PERSON_PLACEMENT_HIDDEN_SUB,
                selected = person.visibility == Visibility.HIDDEN,
                onSelect = { onSetVisibility(person.personId, Visibility.HIDDEN) },
            )
        }

        Gap(AvSpacing.Scale.xl)
        VaultRule()
        Gap(AvSpacing.Scale.base)

        ToggleRow(
            label = VaultCopy.PERSON_UNPROMPTED_TITLE,
            sub = VaultCopy.PERSON_UNPROMPTED_SUB,
            checked = person.surfaceableUnprompted,
            // Hidden words never surface at all, so the switch would be describing something
            // that cannot happen.
            enabled = person.visibility != Visibility.HIDDEN,
            onCheckedChange = { allowed -> onSetSurfaceable(person.personId, allowed) },
        )

        VaultText(
            text = VaultCopy.PERSON_UNPROMPTED_WHY,
            token = AvType.uiSmall,
            colour = colours.inkDim.c(),
            modifier = Modifier.padding(top = AvSpacing.Scale.base.dp),
        )

        Gap(AvSpacing.Scale.xxl)
    }
}
