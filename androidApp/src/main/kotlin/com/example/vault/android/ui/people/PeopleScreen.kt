package com.example.vault.android.ui.people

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
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.PersonRow
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultIconGlyph
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.android.ui.support.backAction
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.Visibility

/**
 * The people who wrote.
 *
 * Note what is *not* on each row: how many things they wrote. `DESIGN.md` §13 — a number turns
 * love into a score, and a list of people ranked by contribution volume is the single most
 * obvious way to build that accidentally. A name, and their standing if it is anything other
 * than ordinary. Nothing else.
 *
 * This list is also not a feed: it is a directory, one tap from a person's own controls.
 */
@Composable
fun PeopleScreen(
    people: List<PersonRow>,
    onOpenPerson: (PersonId) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = palette()

    // Gutter and insets: `VaultScreen`'s defaults, i.e. the generated screen-padding tokens.
    VaultScreen(modifier = modifier) {
        VaultTopBar(eyebrow = VaultCopy.PEOPLE_EYEBROW, leading = backAction(onBack))

        Gap(AvSpacing.Scale.xl)

        // The lead is a promise about other people's words, so it is only said when there are
        // some. With an empty list it would be a reassurance about content that does not exist,
        // printed above nothing — see the KDoc on [VaultCopy.PEOPLE_NONE_YET] for how a person
        // gets here at all now that the route is not drawn while nobody has written.
        VaultText(
            text = if (people.isEmpty()) VaultCopy.PEOPLE_NONE_YET else VaultCopy.PEOPLE_LEAD,
            token = AvType.uiBase,
            colour = colours.inkMuted.c(),
        )

        Gap(AvSpacing.Scale.xl)

        Column(verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.xs.dp)) {
            people.forEach { person ->
                PersonListRow(person = person, onClick = { onOpenPerson(person.personId) })
            }
        }
    }
}

@Composable
private fun PersonListRow(person: PersonRow, onClick: () -> Unit) {
    val colours = palette()
    val standing = VaultCopy.personState(person.state)
    val placement = when (person.visibility) {
        Visibility.NORMAL -> null
        Visibility.ARCHIVED -> VaultCopy.PERSON_PLACEMENT_ARCHIVED
        Visibility.HIDDEN -> VaultCopy.PERSON_PLACEMENT_HIDDEN
    }
    val note = listOfNotNull(standing, placement).joinToString(" · ")

    Row(
        Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(person.displayName, note.takeIf { it.isNotEmpty() })
                    .joinToString(". ")
            }
            .heightIn(min = AvSpacing.Component.rowMinHeight.dp)
            .padding(vertical = AvSpacing.Component.rowPaddingY.dp),
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Scale.md.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            VaultText(person.displayName, AvType.uiLarge, colours.ink.c())
            if (note.isNotEmpty()) {
                VaultText(
                    note,
                    AvType.uiSmall,
                    colours.inkDim.c(),
                    Modifier.padding(top = AvSpacing.Scale.xxs.dp),
                )
            }
        }
        VaultIconGlyph(VaultIcon.CHEVRON_RIGHT, colours.inkDim.c())
    }
}
