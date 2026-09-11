package com.example.vault.android.ui.add

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.vault.AddFailure
import com.example.vault.android.design.AvShapes
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.NewItem
import com.example.vault.android.ui.model.PhotoRef
import com.example.vault.android.ui.support.ActionRow
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultPhoto
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.closeAction
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.android.ui.support.style
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.ItemBody

/**
 * The one composer behind all four add flows.
 *
 * It is the same **two-field scaffold** the contributor form uses — *what happened*, then *why it
 * mattered* — because that pair is what produces specific writing rather than adjectives
 * (`PROMPTS.md` §2, `FEATURES.md` §4.2). Only the labels change per type; what is stored is
 * which half is which, never a flattened `body_text` (`FEATURES.md` §3.1).
 *
 * **No AI anywhere near this screen.** No drafting, no polishing, no suggested phrasing —
 * `FEATURES.md` §1.2 makes that a permanent boundary, not a v1 shortcut. Every field here is
 * optional and none of them is validated into a shape; a photo with nothing written on it is a
 * complete item.
 *
 * The saved-message case is the one that carries a schema consequence: those are somebody else's
 * words that the owner is merely keeping, so the item is stored `authored_by_owner = false` with
 * `provenance = imported`, and it therefore keeps its place in the tier that outranks the
 * owner's own material. The note on the screen tells the owner exactly that.
 */
@Composable
fun ComposeItemScreen(
    kind: AddKind,
    pickedPhoto: PhotoRef?,
    onChoosePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSave: (NewItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * True while the host is committing the last "Keep this". The button is held and the draft
     * stays on screen: the composer no longer leaves until the row has landed — see
     * `VaultScreens.AddYourOwn` and `AddOutcome`.
     */
    busy: Boolean = false,
    /** The last "Keep this" wrote nothing. Said under the button; the draft is untouched. */
    failure: AddFailure? = null,
) {
    val colours = palette()

    var what by rememberSaveable(kind) { mutableStateOf("") }
    var why by rememberSaveable(kind) { mutableStateOf("") }
    var who by rememberSaveable(kind) { mutableStateOf("") }
    var year by rememberSaveable(kind) { mutableStateOf("") }

    val wantsPhoto = kind == AddKind.PHOTO || kind == AddKind.SAVED_MESSAGE
    val hasSomething = pickedPhoto != null ||
        what.isNotBlank() || why.isNotBlank() || who.isNotBlank()

    VaultScreen(
        // Gutter and insets: `VaultScreen`'s defaults, i.e. the generated screen-padding tokens.
        modifier = modifier,
    ) {
        VaultTopBar(eyebrow = title(kind), leading = closeAction(onClose))

        Gap(AvSpacing.Scale.xl)

        if (wantsPhoto) {
            if (pickedPhoto != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, colours.edge.c(), AvShapes.card),
                ) {
                    VaultPhoto(pickedPhoto)
                }
                Gap(AvSpacing.Scale.base)
                Column(verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.xs.dp)) {
                    ActionRow(
                        icon = VaultIcon.PHOTO,
                        label = VaultCopy.COMPOSE_REPLACE_PHOTO,
                        sub = null,
                        onClick = onChoosePhoto,
                        filled = false,
                    )
                    ActionRow(
                        icon = VaultIcon.CLOSE,
                        label = VaultCopy.COMPOSE_REMOVE_PHOTO,
                        sub = null,
                        onClick = onRemovePhoto,
                        filled = false,
                    )
                }
            } else {
                ActionRow(
                    icon = VaultIcon.PHOTO,
                    label = VaultCopy.COMPOSE_CHOOSE_PHOTO,
                    sub = if (kind == AddKind.SAVED_MESSAGE) VaultCopy.ADD_SAVED_SUB else null,
                    onClick = onChoosePhoto,
                )
            }
            Gap(AvSpacing.Scale.lg)
        }

        if (kind == AddKind.SAVED_MESSAGE) {
            VaultField(
                label = VaultCopy.COMPOSE_SAVED_WHO,
                hint = VaultCopy.COMPOSE_SAVED_WHO_HINT,
                value = who,
                onValueChange = { who = it },
                singleLine = true,
            )
            Gap(AvSpacing.Scale.md)
        }

        VaultField(
            label = whatLabel(kind),
            hint = VaultCopy.COMPOSE_OPTIONAL,
            value = what,
            onValueChange = { what = it },
        )

        Gap(AvSpacing.Scale.md)

        VaultField(
            label = whyLabel(kind),
            hint = VaultCopy.COMPOSE_OPTIONAL,
            value = why,
            onValueChange = { why = it },
        )

        if (kind == AddKind.MILESTONE) {
            Gap(AvSpacing.Scale.md)
            VaultField(
                label = VaultCopy.COMPOSE_MILESTONE_WHEN,
                hint = VaultCopy.COMPOSE_MILESTONE_WHEN_HINT,
                value = year,
                onValueChange = { entered -> year = entered.filter { it.isDigit() }.take(4) },
                singleLine = true,
                numeric = true,
            )
        }

        if (kind == AddKind.SAVED_MESSAGE) {
            Gap(AvSpacing.Scale.lg)
            VaultText(
                text = VaultCopy.COMPOSE_SAVED_NOTE,
                token = AvType.uiSmall,
                colour = colours.inkDim.c(),
            )
        }

        Gap(AvSpacing.Scale.xxl)

        // A failed keep is said here, under the fields it left untouched. `TECH.md` §6 keeps
        // exception text out of the app; this is a sentence chosen by the enum, never a message.
        failure?.let(VaultCopy::addFailure)?.let { sentence ->
            VaultText(
                text = sentence,
                token = AvType.uiSmall,
                colour = colours.inkMuted.c(),
                modifier = Modifier.semantics { contentDescription = sentence },
            )
            Gap(AvSpacing.Scale.lg)
        }

        KeepButton(
            enabled = hasSomething && !busy,
            onClick = {
                val body = ItemBody(what.trim(), why.trim()).takeIf { !it.isEmpty }
                val parsedYear = year.toIntOrNull()?.takeIf { it in 1900..2999 }
                onSave(
                    NewItem(
                        kind = kind,
                        body = body,
                        photo = pickedPhoto,
                        eventDate = parsedYear?.let { CalendarDate(it, 1, 1) },
                        eventDatePrecision = if (parsedYear != null) {
                            EventDatePrecision.YEAR
                        } else {
                            EventDatePrecision.UNKNOWN
                        },
                        attributedTo = who.trim().takeIf { it.isNotBlank() },
                    ),
                )
            },
        )
    }
}

private fun title(kind: AddKind): String = when (kind) {
    AddKind.PHOTO -> VaultCopy.COMPOSE_PHOTO_TITLE
    AddKind.SAVED_MESSAGE -> VaultCopy.COMPOSE_SAVED_TITLE
    AddKind.NOTE -> VaultCopy.COMPOSE_NOTE_TITLE
    AddKind.MILESTONE -> VaultCopy.COMPOSE_MILESTONE_TITLE
}

private fun whatLabel(kind: AddKind): String = when (kind) {
    AddKind.PHOTO -> VaultCopy.COMPOSE_PHOTO_WHAT
    AddKind.SAVED_MESSAGE -> VaultCopy.COMPOSE_SAVED_WHAT
    AddKind.NOTE -> VaultCopy.COMPOSE_NOTE_WHAT
    AddKind.MILESTONE -> VaultCopy.COMPOSE_MILESTONE_WHAT
}

private fun whyLabel(kind: AddKind): String = when (kind) {
    AddKind.PHOTO -> VaultCopy.COMPOSE_PHOTO_WHY
    AddKind.SAVED_MESSAGE -> VaultCopy.COMPOSE_SAVED_WHY
    AddKind.NOTE -> VaultCopy.COMPOSE_NOTE_WHY
    AddKind.MILESTONE -> VaultCopy.COMPOSE_MILESTONE_WHY
}

/**
 * A field. The label sits above rather than inside, so it does not vanish the moment someone
 * starts typing — a floating label is a memory test, and this audience should not be given one.
 *
 * Height is a `heightIn(min = …)`: the box grows with what is written and with the text scale,
 * and the screen scrolls. Voice input needs nothing from this screen — the platform keyboard's
 * dictation key writes into it like any other input, which is what `DESIGN.md` §11 means by
 * voice being a first-class path rather than a special mode.
 */
@Composable
private fun VaultField(
    label: String,
    hint: String?,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    numeric: Boolean = false,
) {
    val colours = palette()
    val textStyle = style(AvType.proseInput).copy(color = colours.ink.c())

    Column(modifier.fillMaxWidth()) {
        VaultText(label, AvType.uiSmall, colours.inkMuted.c())
        Gap(AvSpacing.Scale.sm)
        Box(
            Modifier
                .fillMaxWidth()
                .background(colours.surfaceSunken.c(), AvShapes.input)
                .border(1.dp, colours.edgeSubtle.c(), AvShapes.input)
                // A FLOOR, never a height: one control tall for a single line, two for a block
                // of prose. Both come off `AvSpacing.Component.controlHeight` so a change to the
                // token moves the fields with every other control.
                .heightIn(
                    min = AvSpacing.Component.controlHeight.dp * (if (singleLine) 1 else 2),
                )
                .padding(
                    horizontal = AvSpacing.Scale.md.dp,
                    vertical = AvSpacing.Scale.md.dp,
                ),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = label },
                textStyle = textStyle,
                cursorBrush = SolidColor(colours.accent.c()),
                singleLine = singleLine,
                keyboardOptions = KeyboardOptions(
                    capitalization = if (numeric) {
                        KeyboardCapitalization.None
                    } else {
                        KeyboardCapitalization.Sentences
                    },
                    keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
                    imeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
                ),
            )
        }
        if (hint != null) {
            VaultText(
                hint,
                AvType.uiSmall,
                colours.inkDim.c(),
                Modifier.padding(top = AvSpacing.Scale.sm.dp),
            )
        }
    }
}

/** The only filled control in the app, and it is a hairline pill, not a slab. */
@Composable
private fun KeepButton(enabled: Boolean, onClick: () -> Unit) {
    val colours = palette()
    val edge = if (enabled) colours.accentEdge.c() else colours.edgeSubtle.c()
    val ink = if (enabled) colours.accentEmphasis.c() else colours.inkDim.c()

    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = AvSpacing.Component.controlHeight.dp)
            .border(1.dp, edge, AvShapes.pill)
            .pressable(onClick = onClick, enabled = enabled)
            .semantics { contentDescription = VaultCopy.COMPOSE_SAVE }
            .padding(
                horizontal = AvSpacing.Scale.xxl.dp,
                vertical = AvSpacing.Scale.md.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        VaultText(VaultCopy.COMPOSE_SAVE, AvType.uiLarge, ink, align = TextAlign.Center)
    }
}
