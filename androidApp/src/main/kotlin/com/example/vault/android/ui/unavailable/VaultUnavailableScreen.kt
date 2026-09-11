package com.example.vault.android.ui.unavailable

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.vault.AppBootstrap
import com.example.vault.AppSession
import com.example.vault.VaultOpenFailure
import com.example.vault.android.export.ExportActions
import com.example.vault.android.export.ExportController
import com.example.vault.android.export.ExportScreen
import com.example.vault.android.export.ExportStage
import com.example.vault.android.export.ExportUiState
import com.example.vault.android.export.rememberExportLauncher
import com.example.vault.android.safety.CrisisBinding
import com.example.vault.android.safety.CrisisRegion
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.CrisisText
import com.example.vault.android.ui.moment.CrisisResourcesScreen
import com.example.vault.android.ui.support.ActionRow
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultIcon
import com.example.vault.android.ui.support.VaultRule
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The vault would not open, and the app is still here.
 *
 * This face exists because the alternative was a crash loop. Any exception in the open —
 * a Keystore that had not come back after a reboot, a disk with nothing left, a damaged file, a
 * split APK missing the device's native library — used to escape `MainActivity`'s
 * `LaunchedEffect` and take the process down on every launch, forever, with no way to reach the
 * one screen in this app that carries a duty of care (`IDEA.md` §6.1). A person opening this at
 * their worst and being shown a system crash dialog is the exact opposite of what the app is for.
 *
 * So the screen says three true things — nothing has been removed, this usually clears, here is
 * who to call — and offers three routes: try again, the crisis resources, and a copy of whatever
 * this device can still read. No alarm colour, no error chrome (`DESIGN.md` §13).
 */
@Composable
fun VaultUnavailableScreen(
    failure: VaultOpenFailure,
    onTryAgain: () -> Unit,
    onOpenCrisis: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
    crisisText: CrisisText = CrisisText(),
) {
    val colours = palette()

    VaultScreen(modifier = modifier, verticalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.fillMaxWidth()) {
            VaultText(
                text = VaultCopy.UNAVAILABLE_EYEBROW.uppercase(),
                token = AvType.eyebrow,
                colour = colours.inkDim.c(),
            )
            Gap(AvSpacing.Scale.lg)
            VaultText(
                text = VaultCopy.UNAVAILABLE_HEADLINE,
                token = AvType.title,
                colour = colours.ink.c(),
            )
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = VaultCopy.UNAVAILABLE_NOTHING_REMOVED,
                token = AvType.prose,
                colour = colours.inkMuted.c(),
            )
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = VaultCopy.unavailableReason(failure),
                token = AvType.prose,
                colour = colours.inkMuted.c(),
            )

            Gap(AvSpacing.Scale.xxl)

            Column(verticalArrangement = Arrangement.spacedBy(AvSpacing.Scale.xs.dp)) {
                ActionRow(
                    icon = VaultIcon.CHEVRON_RIGHT,
                    label = VaultCopy.UNAVAILABLE_TRY_AGAIN,
                    sub = VaultCopy.UNAVAILABLE_TRY_AGAIN_SUB,
                    onClick = onTryAgain,
                )
                ActionRow(
                    icon = VaultIcon.CHEVRON_RIGHT,
                    label = VaultCopy.UNAVAILABLE_EXPORT,
                    sub = VaultCopy.UNAVAILABLE_EXPORT_SUB,
                    onClick = onExport,
                    filled = false,
                )
            }
        }

        Column(Modifier.fillMaxWidth()) {
            VaultRule()
            Gap(AvSpacing.Scale.base)
            // The same two lines the moment-of-need screen carries, in the same register.
            VaultText(
                text = crisisText.entryLead,
                token = AvType.uiSmall,
                colour = colours.inkDim.c(),
            )
            ActionRow(
                icon = VaultIcon.CHEVRON_RIGHT,
                label = crisisText.entryLink,
                sub = null,
                onClick = onOpenCrisis,
                filled = false,
            )
        }
    }
}

/**
 * The unavailable face, with its two sub-screens, wired.
 *
 * Held outside `AppRoot` on purpose: the navigator, the screens and the vault's composition
 * locals all assume a vault that is at least *opening*, and this is the state in which none of
 * that can be trusted. The flow is two booleans and a back handler, which is all it needs to be.
 *
 * The crisis binding is resolved the way `ui.vaultScreens` resolves it — the worldwide list at
 * once, the device's own region swapped in from `Dispatchers.IO` — so this screen answers from
 * its first frame and never waits on the vault it is standing in for.
 */
@Composable
fun VaultUnavailableFlow(session: AppSession, failure: VaultOpenFailure) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var crisisOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }

    val universal = remember(context) { CrisisBinding.forDevice(context, CrisisRegion.INTERNATIONAL) }
    var detected by remember(context) { mutableStateOf<CrisisBinding?>(null) }
    LaunchedEffect(context) {
        if (detected == null) detected = withContext(Dispatchers.IO) { CrisisBinding.forDevice(context) }
    }
    val binding = detected ?: universal
    val crisisText = remember(binding) {
        CrisisText(
            entryLead = binding.copy.entryLead,
            entryLink = binding.copy.entryLink,
            title = binding.copy.title,
            intro = binding.copy.intro,
            reassurance = binding.copy.reassurance,
            emergencySentence = binding.emergencySentence,
        )
    }

    BackHandler(enabled = crisisOpen || exportOpen) {
        crisisOpen = false
        exportOpen = false
    }

    when {
        crisisOpen -> CrisisResourcesScreen(
            resources = binding.resources,
            onUse = { resource -> binding.open(context, resource) },
            onClose = { crisisOpen = false },
            text = crisisText,
        )

        exportOpen -> UnavailableExport(session = session, onClose = { exportOpen = false })

        else -> VaultUnavailableScreen(
            failure = failure,
            onTryAgain = { scope.launch { session.retry() } },
            onOpenCrisis = { crisisOpen = true },
            onExport = { exportOpen = true },
            crisisText = crisisText,
        )
    }
}

/**
 * Export from the unavailable face.
 *
 * `ExportController` reads the database through a provider, so this composes on a device whose
 * vault did not open: when there is genuinely nothing readable it says so rather than failing,
 * and the moment a retry succeeds the same screen exports the real thing. The vault id comes from
 * the identity the session restored; with none there is nothing to name a copy of, and the button
 * is not offered.
 */
@Composable
private fun UnavailableExport(session: AppSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller: ExportController = remember(context) { AppBootstrap.export(context) }
    val vaultId = session.identity?.vaultId

    var state by remember { mutableStateOf(ExportUiState(hasVault = vaultId != null)) }

    val launcher = rememberExportLauncher(controller) { destination: Uri? ->
        val id = vaultId
        if (destination == null || id == null) return@rememberExportLauncher
        scope.launch {
            state = state.copy(stage = ExportStage.PREPARING, result = null)
            val result = controller.export(id, destination) { stage -> state = state.copy(stage = stage) }
            state = state.copy(stage = ExportStage.DONE, result = result)
        }
    }

    BackHandler(onBack = onClose)

    ExportScreen(
        state = state,
        actions = ExportActions(
            onChooseDestination = { launcher.launch(controller.suggestedFileName()) },
        ),
    )
}
