package com.example.vault.android.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.minimumTouchTarget
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.android.ui.support.style
import com.example.vault.shared.design.generated.AvRadius
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvTextStyle
import com.example.vault.shared.design.generated.AvType

/**
 * Three controls the sign-in, recovery and export screens all need, and that `ui.support` does not
 * carry: a pill, a text field, and a text-only link with a real touch target.
 *
 * They live here rather than being written twice because there are exactly two callers and one of
 * them is in another package. That is not where they belong.
 *
 * TODO(ui) — move [QuietButton], [QuietTextField] and [QuietLink] into
 *  `com.example.vault.android.ui.support.Primitives` alongside `VaultText` and `pressable`, and
 *  delete this file. Every other screen in the app will want them, and a primitive that lives in
 *  a feature package is one that gets copied.
 *
 * Both are built from tokens only — `AvSpacing.Component.controlHeight`, `AvRadius.pill`,
 * `AvRadius.input`, `AvType` — and neither has a fixed height. `heightIn(min = …)` throughout,
 * because at 200% text scaling a fixed control clips its own label and contributors skew old
 * (`DESIGN.md` §11).
 */
@Composable
internal fun QuietButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    emphasis: Boolean = true,
) {
    val colours = palette()
    Box(
        modifier
            .heightIn(min = AvSpacing.Component.controlHeight.dp)
            .border(
                width = 1.dp,
                color = if (emphasis) colours.accentEdge.c() else colours.edge.c(),
                shape = RoundedCornerShape(AvRadius.pill.dp),
            )
            .pressable(onClick = onClick, enabled = enabled)
            .padding(
                horizontal = AvSpacing.Scale.xxl.dp,
                vertical = AvSpacing.Scale.md.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        VaultText(
            text = label,
            token = AvType.uiLarge,
            colour = when {
                !enabled -> colours.inkDim.c()
                emphasis -> colours.accentEmphasis.c()
                else -> colours.inkMuted.c()
            },
            align = TextAlign.Center,
        )
    }
}

/**
 * A quiet text affordance — "Not now", "I cannot get in", "Send another one".
 *
 * It exists because `Modifier.pressable` adds a click and a press scale and **no size floor**:
 * Compose Foundation's `clickable`, unlike a Material component, does not expand the touch target
 * beyond the text it wraps. A 13sp label is a hit rectangle of about nineteen density-independent
 * pixels, and "I cannot get in" is the entry to account recovery — the single worst place in this
 * app to put the smallest target, since the person reaching for it is frightened and, per
 * `TECH.md` §7, often older with less steady aim.
 *
 * So the box carries [minimumTouchTarget] as a *minimum* in both directions and the label sits
 * centred inside it. `wrapContentHeight` keeps the text centred as the box grows, and nothing
 * here is a fixed size: at 200% text scale the label grows and the box grows with it
 * (`DESIGN.md` §11).
 */
@Composable
internal fun QuietLink(
    label: String,
    onClick: () -> Unit,
    colour: Color,
    modifier: Modifier = Modifier,
    token: AvTextStyle = AvType.uiSmall,
    enabled: Boolean = true,
    align: TextAlign? = null,
) {
    Box(
        modifier
            .sizeIn(minWidth = minimumTouchTarget, minHeight = minimumTouchTarget)
            .pressable(onClick = onClick, enabled = enabled),
        contentAlignment = if (align == TextAlign.Center) Alignment.Center else Alignment.CenterStart,
    ) {
        VaultText(
            text = label,
            token = token,
            colour = colour,
            align = align,
            modifier = Modifier.wrapContentHeight(),
        )
    }
}

/**
 * A single-line field.
 *
 * `BasicTextField` rather than a Material one, for the reason `ui.support.Primitives` gives:
 * Material's field arrives with its own opinions about elevation, shape, label animation and
 * ripple, and every one of them is wrong on this ground.
 *
 * The keyboard, the text selection handles and the paste menu are all the platform's own — that
 * is `DESIGN.md` §2's second carve-out, and it is muscle memory rather than aesthetics. Nothing
 * here overrides them.
 */
@Composable
internal fun QuietTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: () -> Unit = {},
) {
    val colours = palette()
    val textStyle = style(AvType.proseInput).copy(color = colours.ink.c())

    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = AvSpacing.Component.controlHeight.dp)
            .background(colours.surfaceSunken.c(), RoundedCornerShape(AvRadius.input.dp))
            .border(1.dp, colours.edgeSubtle.c(), RoundedCornerShape(AvRadius.input.dp))
            .padding(
                horizontal = AvSpacing.Component.rowPaddingX.dp,
                vertical = AvSpacing.Component.rowPaddingY.dp,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            VaultText(
                text = placeholder,
                token = AvType.proseInput,
                colour = colours.inkDim.c(),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = textStyle,
            singleLine = true,
            cursorBrush = SolidColor(colours.accent.c()),
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = KeyboardActions(
                onDone = { onImeAction() },
                onGo = { onImeAction() },
                onSend = { onImeAction() },
            ),
        )
    }
}
