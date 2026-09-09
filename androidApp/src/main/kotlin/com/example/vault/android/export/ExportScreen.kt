package com.example.vault.android.export

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import com.example.vault.android.auth.QuietButton
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * "Keep a copy."
 *
 * ### Why the copy on this screen is written the way it is
 *
 * This is the screen someone reaches when they are worried. `TECH.md` §7 names the case: locked
 * out of a vault containing messages from a person who has died. So the screen does two things
 * and refuses a third:
 *
 * · It says what the archive *is* — a folder of files that opens in a browser, with no app and no
 *   account — because that is the reassurance, not the mechanism.
 * · It says where the copy should go: **not this phone**. One copy is not a copy.
 * · It never says how many messages there are. `DESIGN.md` §13 has no exception for progress
 *   indicators; "47 of 112" is a score with a progress bar around it. [ExportStage] is rendered
 *   as a stage in words.
 */
@Immutable
data class ExportUiState(
    val stage: ExportStage? = null,
    val result: ExportResult? = null,
    /** False when this device holds no vault yet, in which case the button is not offered. */
    val hasVault: Boolean = true,
) {
    val busy: Boolean get() = stage != null && stage != ExportStage.DONE
}

@Stable
class ExportActions(
    /** Opens the system file picker. See [rememberExportLauncher]. */
    val onChooseDestination: () -> Unit = {},
)

@Composable
fun ExportScreen(
    state: ExportUiState,
    actions: ExportActions,
    modifier: Modifier = Modifier,
) {
    val colours = palette()

    // VaultScreen for its verticalScroll — `ui.support.Scaffold` calls it the accessibility
    // contract, and `DESIGN.md` §11 forbids clipping. At 200% text scale the three paragraphs
    // above the button are taller than the viewport on their own, and the button below them is
    // the whole screen.
    VaultScreen(modifier = modifier) {
        VaultText(
            text = ExportCopy.EYEBROW.uppercase(),
            token = AvType.eyebrow,
            colour = colours.inkDim.c(),
        )
        Gap(AvSpacing.Scale.lg)

        VaultText(
            text = ExportCopy.HEADLINE,
            token = AvType.title,
            colour = colours.ink.c(),
        )
        Gap(AvSpacing.Scale.md)

        VaultText(
            text = ExportCopy.BODY,
            token = AvType.prose,
            colour = colours.inkMuted.c(),
        )
        Gap(AvSpacing.Scale.md)

        VaultText(
            text = ExportCopy.WHERE,
            token = AvType.uiSmall,
            colour = colours.inkDim.c(),
        )
        Gap(AvSpacing.Scale.xxl)

        if (state.hasVault) {
            QuietButton(
                label = ExportCopy.CHOOSE,
                onClick = actions.onChooseDestination,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            VaultText(
                text = ExportCopy.NOTHING_YET,
                token = AvType.uiBase,
                colour = colours.inkDim.c(),
            )
        }

        state.stage?.takeIf { it != ExportStage.DONE }?.let { stage ->
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = stage.sentence(),
                token = AvType.uiSmall,
                colour = colours.inkMuted.c(),
            )
        }

        state.result?.let { result ->
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = result.sentence(),
                token = AvType.uiBase,
                colour = colours.inkMuted.c(),
            )
            if (result is ExportResult.Written && result.mediaMissing) {
                Gap(AvSpacing.Scale.sm)
                VaultText(
                    text = ExportCopy.MEDIA_MISSING,
                    token = AvType.uiSmall,
                    colour = colours.inkDim.c(),
                )
            }
        }

        Gap(AvSpacing.Scale.xl)
    }
}

/**
 * Wires the Storage Access Framework.
 *
 * `CreateDocument` puts the archive wherever the owner chooses — Drive, a memory card, a folder
 * they will find again — and needs **no storage permission**, which matters beyond the usual
 * reasons here: a runtime permission prompt in the middle of "get my mother's messages off this
 * phone" is the wrong thing to ask for at the wrong moment.
 *
 * The launcher returns null when the owner backs out. That is [ExportFailure.Cancelled] and the
 * screen shows nothing at all for it.
 */
@Composable
fun rememberExportLauncher(
    controller: ExportController,
    onResult: (Uri?) -> Unit,
): ManagedActivityResultLauncher<String, Uri?> =
    rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(controller.mimeType),
        onResult = onResult,
    )

/** Stage, in words. No count, no percentage, no bar. */
internal fun ExportStage.sentence(): String = when (this) {
    ExportStage.PREPARING -> ExportCopy.STAGE_PREPARING
    ExportStage.GATHERING -> ExportCopy.STAGE_GATHERING
    ExportStage.WRITING -> ExportCopy.STAGE_WRITING
    ExportStage.COPYING_MEDIA -> ExportCopy.STAGE_MEDIA
    ExportStage.DONE -> ExportCopy.STAGE_DONE
}

internal fun ExportResult.sentence(): String = when (this) {
    is ExportResult.Written -> when (origin) {
        ExportOrigin.SERVER -> ExportCopy.DONE_COMPLETE
        ExportOrigin.LOCAL -> ExportCopy.DONE_LOCAL
    }

    is ExportResult.Failed -> when (failure) {
        ExportFailure.Cancelled -> ""
        ExportFailure.CannotWrite -> ExportCopy.ERROR_CANNOT_WRITE
        ExportFailure.NothingToExport -> ExportCopy.NOTHING_YET
        ExportFailure.Unknown -> ExportCopy.ERROR_UNKNOWN
    }
}

/**
 * The words.
 *
 * TODO(i18n) — into `res/values` and `res/values-hi` string resources with `VaultCopy`, once the res tree is one place's
 *  to edit. `TECH.md` §3.1 puts i18n on day one.
 */
internal object ExportCopy {

    const val EYEBROW = "Keep a copy"

    const val HEADLINE = "Take everything with you, whenever you like."

    const val BODY =
        "This saves the whole vault as a folder of ordinary files — the messages, the photos, " +
            "and a page that opens in any web browser. It needs no app, no account and no " +
            "internet to read, now or in twenty years."

    const val WHERE =
        "Put it somewhere that is not this phone. One copy is not a copy."

    const val CHOOSE = "Choose where to save it"

    const val NOTHING_YET = "There is nothing in this vault to save yet."

    const val STAGE_PREPARING = "Getting ready…"
    const val STAGE_GATHERING = "Reading the vault…"
    const val STAGE_WRITING = "Writing the messages…"
    const val STAGE_MEDIA = "Copying the photos…"
    const val STAGE_DONE = "Saved."

    const val DONE_COMPLETE = "Saved. That is the whole vault."
    const val DONE_LOCAL =
        "Saved. That is everything this phone has. If it has been offline for a while, do this " +
            "again once it has caught up."

    const val MEDIA_MISSING =
        "Some photos had not been downloaded to this phone yet, so they are not in the file. " +
            "They are not lost — there is a note in the folder explaining it."

    const val ERROR_CANNOT_WRITE = "That did not save. There may be no room where you chose."
    const val ERROR_UNKNOWN = "That did not save. Try again, or try somewhere else."
}
