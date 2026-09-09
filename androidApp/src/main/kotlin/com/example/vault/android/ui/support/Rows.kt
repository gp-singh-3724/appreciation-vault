package com.example.vault.android.ui.support

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.vault.android.design.AvShapes
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * The row from the artboards: an icon, a label, and a line of explanation under it.
 *
 * **Content-sized.** `rowMinHeight` is a floor, and the icon, the label and the sub-label all
 * scale with the reader's text size, so at 200% the row is simply taller. A fixed height here is
 * the exact failure `DESIGN.md` §11 names, and it would land on the audience this product cares
 * most about.
 */
@Composable
fun ActionRow(
    icon: VaultIcon,
    label: String,
    sub: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: VaultIcon? = null,
    trailingTint: Color? = null,
    filled: Boolean = true,
) {
    val colours = palette()
    val description = if (sub != null) "$label. $sub" else label

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (filled) {
                    Modifier
                        .background(
                            colours.surfaceSunken.c(),
                            AvShapes.row,
                        )
                        .border(
                            1.dp,
                            colours.edgeSubtle.c(),
                            AvShapes.row,
                        )
                } else {
                    Modifier
                },
            )
            .pressable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .heightIn(min = AvSpacing.Component.rowMinHeight.dp)
            .padding(
                horizontal = if (filled) AvSpacing.Component.rowPaddingX.dp else 0.dp,
                vertical = AvSpacing.Component.rowPaddingY.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Scale.md.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VaultIconGlyph(icon = icon, tint = colours.inkMuted.c())

        Column(Modifier.weight(1f)) {
            VaultText(label, AvType.uiLarge, colours.ink.c())
            if (sub != null) {
                VaultText(
                    sub,
                    AvType.uiSmall,
                    colours.inkDim.c(),
                    Modifier.padding(top = AvSpacing.Scale.xxs.dp),
                )
            }
        }

        if (trailing != null) {
            VaultIconGlyph(icon = trailing, tint = trailingTint ?: colours.inkMuted.c())
        }
    }
}

/**
 * One of a set of mutually exclusive choices — where a contributor's words sit.
 *
 * Announced with `Role.RadioButton` so TalkBack says "selected"/"not selected" rather than
 * leaving a sighted-only distinction on screen.
 */
@Composable
fun ChoiceRow(
    label: String,
    sub: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (selected) colours.surfaceSunken.c() else Color.Transparent,
                AvShapes.row,
            )
            .border(
                1.dp,
                if (selected) colours.accentEdge.c() else colours.edgeSubtle.c(),
                AvShapes.row,
            )
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .semantics(mergeDescendants = true) { contentDescription = "$label. $sub" }
            .heightIn(min = AvSpacing.Component.rowMinHeight.dp)
            .padding(
                horizontal = AvSpacing.Component.rowPaddingX.dp,
                vertical = AvSpacing.Component.rowPaddingY.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Scale.md.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionDot(selected = selected)
        Column(Modifier.weight(1f)) {
            VaultText(label, AvType.uiLarge, colours.ink.c())
            VaultText(
                sub,
                AvType.uiSmall,
                colours.inkDim.c(),
                Modifier.padding(top = AvSpacing.Scale.xxs.dp),
            )
        }
    }
}

@Composable
private fun SelectionDot(selected: Boolean) {
    val colours = palette()
    val reducedMotion = rememberReducedMotion()
    val fill by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tapSpring.composeRespecting(reducedMotion),
        label = "selection",
    )
    val side = iconSize(18f)
    val ring = if (selected) colours.accent.c() else colours.edge.c()
    val core = colours.accent.c()

    Canvas(Modifier.size(side).clearAndSetSemantics { }) {
        val radius = size.minDimension / 2f
        drawCircle(
            color = ring,
            radius = radius - 0.75f.dp.toPx(),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f.dp.toPx()),
        )
        if (fill > 0f) {
            drawCircle(color = core, radius = (radius - 5f.dp.toPx()) * fill)
        }
    }
}

/**
 * A switch, drawn rather than imported, for the one setting in this app that genuinely is a
 * switch: whether a person's words may reach the owner unasked.
 */
@Composable
fun ToggleRow(
    label: String,
    sub: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colours = palette()
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics(mergeDescendants = true) { contentDescription = "$label. $sub" }
            .heightIn(min = AvSpacing.Component.rowMinHeight.dp)
            .padding(vertical = AvSpacing.Component.rowPaddingY.dp),
        horizontalArrangement = Arrangement.spacedBy(AvSpacing.Scale.lg.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            VaultText(
                label,
                AvType.uiLarge,
                if (enabled) colours.ink.c() else colours.inkDim.c(),
            )
            VaultText(
                sub,
                AvType.uiSmall,
                colours.inkDim.c(),
                Modifier.padding(top = AvSpacing.Scale.xxs.dp),
            )
        }
        SwitchTrack(checked = checked, enabled = enabled)
    }
}

@Composable
private fun SwitchTrack(checked: Boolean, enabled: Boolean) {
    val colours = palette()
    val reducedMotion = rememberReducedMotion()
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tapSpring.composeRespecting(reducedMotion),
        label = "switch",
    )
    val off = colours.markIdle.c()
    val on = colours.accent.c()
    val knob = if (enabled) colours.ground.c() else colours.surfaceSunken.c()
    val width = iconSize(30f)
    val height = iconSize(18f)

    Canvas(Modifier.size(width, height).clearAndSetSemantics { }) {
        val radius = size.height / 2f
        drawRoundRect(
            color = lerp(off, on, progress),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
        )
        val travel = size.width - size.height
        drawCircle(
            color = knob,
            radius = radius - 2.5f.dp.toPx(),
            center = Offset(radius + travel * progress, radius),
        )
    }
}
