package com.example.vault.android.export

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.example.vault.R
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
 *
 * The words themselves are in `res/values/strings.xml` under `export_*`, with Hindi in
 * `res/values-hi/`. They moved out of a Kotlin `ExportCopy` object because `TECH.md` §3.1 puts
 * i18n on day one and Hindi cannot ship from string literals; the paragraphs above are why they
 * say what they say, and they stay here, next to the screen that has to keep obeying them.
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
            text = stringResource(R.string.export_eyebrow).uppercase(),
            token = AvType.eyebrow,
            colour = colours.inkDim.c(),
        )
        Gap(AvSpacing.Scale.lg)

        VaultText(
            text = stringResource(R.string.export_headline),
            token = AvType.title,
            colour = colours.ink.c(),
        )
        Gap(AvSpacing.Scale.md)

        VaultText(
            text = stringResource(R.string.export_body),
            token = AvType.prose,
            colour = colours.inkMuted.c(),
        )
        Gap(AvSpacing.Scale.md)

        VaultText(
            text = stringResource(R.string.export_where),
            token = AvType.uiSmall,
            colour = colours.inkDim.c(),
        )
        Gap(AvSpacing.Scale.xxl)

        if (state.hasVault) {
            QuietButton(
                label = stringResource(R.string.export_choose),
                onClick = actions.onChooseDestination,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            VaultText(
                text = stringResource(R.string.export_nothing_yet),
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
                    text = stringResource(R.string.export_media_missing),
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

/**
 * Stage, in words. No count, no percentage, no bar.
 *
 * `@Composable` only because the words live in `res/values/strings.xml` now, and
 * [stringResource] needs a composition to read the right locale's copy out of. Nothing about the
 * mapping itself is stateful — hence `@ReadOnlyComposable`, which keeps it out of recomposition
 * bookkeeping entirely.
 */
@Composable
@ReadOnlyComposable
internal fun ExportStage.sentence(): String = when (this) {
    ExportStage.PREPARING -> stringResource(R.string.export_stage_preparing)
    ExportStage.GATHERING -> stringResource(R.string.export_stage_gathering)
    ExportStage.WRITING -> stringResource(R.string.export_stage_writing)
    ExportStage.COPYING_MEDIA -> stringResource(R.string.export_stage_media)
    ExportStage.DONE -> stringResource(R.string.export_stage_done)
}

/** The outcome, in one sentence. Cancelling says nothing at all — see [ExportFailure.Cancelled]. */
@Composable
@ReadOnlyComposable
internal fun ExportResult.sentence(): String = when (this) {
    is ExportResult.Written -> when (origin) {
        ExportOrigin.SERVER -> stringResource(R.string.export_done_complete)
        ExportOrigin.LOCAL -> stringResource(R.string.export_done_local)
    }

    is ExportResult.Failed -> when (failure) {
        ExportFailure.Cancelled -> ""
        ExportFailure.CannotWrite -> stringResource(R.string.export_error_cannot_write)
        ExportFailure.NothingToExport -> stringResource(R.string.export_nothing_yet)
        ExportFailure.Unknown -> stringResource(R.string.export_error_unknown)
    }
}
