package com.example.vault.android.ui.moment

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.vault.android.design.AvShapes
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.CrisisText
import com.example.vault.android.ui.model.Voices
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.TopBarAction
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultRule
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.VaultTopBar
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.minimumTouchTarget
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.android.ui.support.style
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * The moment of need (`DESIGN.md` §8.4).
 *
 * **One affordance, and it serves exactly one item.** Not a list, not a "browse your vault", not
 * a home screen with sections. Someone opening this at 3am has approximately one decision in
 * them, so the screen offers one: *read one*. The host answers it by running
 * `SurfacingEngine.select`, which returns a single `ItemId` and — because others' words are a
 * hard tier there, not a heavy weight — will hand back somebody else's words whenever any exist.
 *
 * **No mood detection, ever** (`FEATURES.md` §4.4). This screen does not know how the person is
 * and never asks. It looks identical at 3am and at 3pm.
 *
 * **Crisis resources are present from v1** (`IDEA.md` §6.1), one tap away, at the bottom, in the
 * same warm ink as everything else. Not a red banner, not an interstitial, not something that
 * appears when the app thinks you are sad. Quiet and always there is the whole design: it has to
 * be findable by someone who is not going to go looking.
 */
@Composable
fun MomentOfNeedScreen(
    voices: Voices,
    onAskForOne: () -> Unit,
    onOpenCrisis: () -> Unit,
    onAdd: () -> Unit,
    onOpenPeople: () -> Unit,
    modifier: Modifier = Modifier,
    crisisText: CrisisText = CrisisText(),
) {
    val colours = palette()

    VaultScreen(
        modifier = modifier,
        horizontalPadding = AvSpacing.Scale.xxl.dp,
        // The bottom inset is `VaultScreen`'s default, i.e. the generated token.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Quiet, unlabelled routes to everything else in the app. They sit where a title bar
        // would and carry no fill, so the screen still reads as one affordance.
        //
        // "The people who wrote" is drawn only when somebody has. A vault the owner seeded
        // alone — `FEATURES.md` §1.1's second front door, and the whole point of the wide vault
        // — has items and no contributors, and this screen already says so two lines below in
        // [VaultCopy.MOMENT_NOTHING_YET]: *"Nothing has been written for you yet."* Drawing the
        // route to a directory of nobody underneath that sentence is the empty state's
        // `onWriteForSomeoneElse` defect in a second place: a fully styled tap target that opens
        // a heading, a reassurance about words that do not exist, and no rows. Rendered is not
        // the same as works, and on this screen a tap that appears to fail costs somebody who
        // had one decision in them.
        //
        // Decided from [voices] rather than from a nullable callback, unlike the empty state's
        // row: this is not "no build has a destination for it" but "there is nobody to list",
        // which is a fact about the vault that this screen is already holding and rendering. A
        // caller cannot get it wrong because a caller is not asked.
        VaultTopBar(
            eyebrow = null,
            trailing = listOfNotNull(
                TopBarAction(VaultIcon.PEOPLE, VaultCopy.MOMENT_PEOPLE, onOpenPeople)
                    .takeUnless { voices.isNone },
                TopBarAction(VaultIcon.PLUS, VaultCopy.MOMENT_ADD, onAdd),
            ),
        )

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AvSpacing.Scale.lg.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VaultText(
                text = VaultCopy.peopleHaveWritten(voices),
                token = AvType.prose,
                colour = colours.inkMuted.c(),
                align = TextAlign.Center,
            )

            Gap(AvSpacing.Scale.xxxl)

            ReadOneAffordance(onClick = onAskForOne)
        }

        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VaultText(
                text = VaultCopy.MOMENT_ONE_AT_A_TIME,
                token = AvType.uiSmall,
                colour = colours.inkDim.c(),
                align = TextAlign.Center,
            )
            Gap(AvSpacing.Scale.xl)
            VaultRule()
            Gap(AvSpacing.Scale.base)
            CrisisLine(text = crisisText, onOpenCrisis = onOpenCrisis)
        }
    }
}

/**
 * The circle from `design/Moment.dc.html`, measured there at 214dp across.
 *
 * It is the one dimension on these screens the generated set does not yet carry — it belongs in
 * `shared/design/spacing.json` as `component.readOneDiameter`, next to `cardWidth`, and should
 * move there with the next token change. It is a single named value rather than a number typed
 * into a modifier so that the move is one line.
 *
 * A FLOOR, never a size: `AvShapes`' rule about `rowMinHeight` and `controlHeight` applies here
 * too.
 */
private val readOneMinDiameter = 214.dp

/**
 * The one thing on the screen.
 *
 * A circle, because a circle has no direction and nothing to read into it, and because at this
 * size it is impossible to miss with a shaking hand. It is **content-sized**:
 * [readOneMinDiameter] is a `defaultMinSize` floor, so at 200% text scale the ring grows around
 * the words rather than cropping them — which is exactly the failure a fixed box would produce
 * for the audience most likely to be running large type.
 */
@Composable
private fun ReadOneAffordance(onClick: () -> Unit) {
    val colours = palette()
    Box(
        Modifier
            .defaultMinSize(minWidth = readOneMinDiameter, minHeight = readOneMinDiameter)
            .background(colours.surfaceSunken.c(), CircleShape)
            .border(1.dp, colours.accentEdge.c(), CircleShape)
            .pressable(onClick = onClick)
            .semantics { contentDescription = VaultCopy.MOMENT_READ_ONE }
            .padding(horizontal = AvSpacing.Scale.xxl.dp, vertical = AvSpacing.Scale.xl.dp),
        contentAlignment = Alignment.Center,
    ) {
        VaultText(
            text = VaultCopy.MOMENT_READ_ONE,
            token = AvType.prose,
            colour = colours.accentEmphasis.c(),
            align = TextAlign.Center,
        )
    }
}

/**
 * "If you want to talk to someone tonight — here is who to call."
 *
 * The sentence, not the link, is the design. It offers rather than alarms, it does not name a
 * condition, and it is phrased so that reading it costs nothing. The underline is the only
 * decoration in the app.
 */
@Composable
private fun CrisisLine(text: CrisisText, onOpenCrisis: () -> Unit) {
    val colours = palette()
    val linkStyle = style(AvType.uiSmall).copy(
        color = colours.accent.c(),
        textDecoration = TextDecoration.Underline,
    )

    // On screen the em dash is a join between two printed lines, and the second line supplies
    // what it joins to — so it is trimmed off the first.
    val lead = text.entryLead.trimEnd().removeSuffix("—").trim()

    // Spoken, the whole sentence is one offer, so the announcement is the authored line intact.
    // `pressable` merges the descendants, so this description REPLACES the two lines below
    // rather than adding to them: it has to carry the whole offer of help, because it is the
    // only thing a screen-reader user hears on the one control in this app with a duty of care.
    val spokenOffer = "${text.entryLead} ${text.entryLink}"

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minimumTouchTarget)
            .background(colours.ground.c(), AvShapes.row)
            .pressable(onClick = onOpenCrisis)
            .semantics { contentDescription = spokenOffer }
            .padding(vertical = AvSpacing.Scale.base.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            VaultText(
                text = lead,
                token = AvType.uiSmall,
                colour = colours.inkDim.c(),
                align = TextAlign.Center,
            )
            androidx.compose.foundation.text.BasicText(
                text = text.entryLink,
                style = linkStyle.copy(textAlign = TextAlign.Center),
                modifier = Modifier.padding(top = AvSpacing.Scale.xs.dp),
            )
        }
    }
}
