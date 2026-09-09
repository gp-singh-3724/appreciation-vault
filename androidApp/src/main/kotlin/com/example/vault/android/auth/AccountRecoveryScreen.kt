package com.example.vault.android.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
import com.example.vault.shared.design.generated.AvRadius
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * Account recovery.
 *
 * ### Why this screen exists at all
 *
 * `TECH.md` §7 lists what actually breaks at scale, and support is second on it — *"and it is the
 * worst kind. Someone locked out of a vault containing messages from a person who has died is not
 * a normal ticket. Account recovery deserves real design attention, well before it is needed."*
 * §8 repeats it: *"Account recovery is a first-class feature. Design it before launch."*
 *
 * This is that design. It is four routes and an order, and the order is the design:
 *
 *  1. **Say nothing is gone.** First, before any instruction. The person arriving here is
 *     frightened, and every second spent reading options while still believing the messages are
 *     deleted is a second of unnecessary harm. It is also simply true — vaults are never deleted
 *     (`TECH.md` C2) and `export_vault`, `sync_pull` and the vault row are all still there.
 *  2. **Export what is on this phone, now.** Before trying anything. Whatever has synced is real,
 *     it needs no account, and it can be somewhere safe within a minute. This is the route that
 *     works even in the case nothing else does, which is why it sits above the sign-in attempts
 *     rather than below them as a consolation.
 *  3. **The two ways back in** — the email address, then the Google account. Framed as *which*
 *     account, not as *sign in*: people almost always still have access, they have simply
 *     forgotten which of three addresses they used.
 *  4. **The address itself is gone.** The one case that needs a human, said plainly, with the one
 *     instruction that matters: do not delete the app.
 *
 * ### What is deliberately absent
 *
 * No security questions, no recovery codes, no "trusted contact" flow. Every one of them is a
 * second credential to lose, and each would have to be set up on the happy path — where it reads
 * as this product predicting that you will lose access to your dead mother's messages. The
 * recovery mechanism that actually works here is **the export**, and it is offered constantly
 * rather than configured once.
 */
@Stable
class RecoveryActions(
    val onBack: () -> Unit = {},
    /** Straight into the Storage Access Framework. Needs no session and no network. */
    val onExport: () -> Unit = {},
    val onTryEmail: () -> Unit = {},
    val onTryGoogle: () -> Unit = {},
    /** Opens the support channel — a mail client, or whatever the shell wires up. */
    val onContactSupport: () -> Unit = {},
)

@Composable
fun AccountRecoveryScreen(
    actions: RecoveryActions,
    modifier: Modifier = Modifier,
    /** Hidden when there is no Google client id in this build. */
    googleAvailable: Boolean = false,
    /** False when this device has never held a vault, in which case there is nothing to export. */
    hasLocalVault: Boolean = true,
) {
    val colours = palette()

    // VaultScreen for its verticalScroll, which `ui.support.Scaffold` calls the accessibility
    // contract. This screen is an eyebrow, a two-line reassurance, up to three multi-line rows, a
    // heading, a paragraph and a button; at 200% text scale that is far taller than a phone
    // viewport, and the part that would fall off the bottom is "Write to us" — the only route for
    // the one recovery case that needs a human (`DESIGN.md` §11, `TECH.md` §7).
    VaultScreen(modifier = modifier) {
        VaultText(
            text = AuthCopy.RECOVERY_EYEBROW.uppercase(),
            token = AvType.eyebrow,
            colour = colours.inkDim.c(),
        )
        Gap(AvSpacing.Scale.lg)

        // First, and in the body serif rather than the UI sans: this is the sentence they came
        // for, and it should read as a person saying it rather than as interface chrome.
        VaultText(
            text = AuthCopy.RECOVERY_REASSURANCE,
            token = AvType.prose,
            colour = colours.ink.c(),
        )
        Gap(AvSpacing.Scale.xxl)

        if (hasLocalVault) {
            RecoveryRow(
                title = AuthCopy.RECOVERY_EXPORT_TITLE,
                body = AuthCopy.RECOVERY_EXPORT_BODY,
                onClick = actions.onExport,
            )
            Gap(AvSpacing.Component.rowGap)
        }

        RecoveryRow(
            title = AuthCopy.RECOVERY_EMAIL_TITLE,
            body = AuthCopy.RECOVERY_EMAIL_BODY,
            onClick = actions.onTryEmail,
        )

        if (googleAvailable) {
            Gap(AvSpacing.Component.rowGap)
            RecoveryRow(
                title = AuthCopy.RECOVERY_GOOGLE_TITLE,
                body = AuthCopy.RECOVERY_GOOGLE_BODY,
                onClick = actions.onTryGoogle,
            )
        }

        Gap(AvSpacing.Scale.xxl)

        // The last case, set apart by a gap rather than by a warning colour. It is the worst
        // outcome, not an alarm, and colouring it red would make the whole screen feel like one.
        VaultText(
            text = AuthCopy.RECOVERY_LOST_TITLE,
            token = AvType.uiLarge,
            colour = colours.ink.c(),
        )
        Gap(AvSpacing.Scale.sm)
        VaultText(
            text = AuthCopy.RECOVERY_LOST_BODY,
            token = AvType.uiSmall,
            colour = colours.inkMuted.c(),
        )
        Gap(AvSpacing.Scale.md)
        QuietButton(
            label = AuthCopy.RECOVERY_CONTACT,
            onClick = actions.onContactSupport,
            emphasis = false,
        )
    }
}

/**
 * One route out.
 *
 * The row from `design/Empty.dc.html`: sunken ground, hairline edge, label over a quieter
 * sub-line. Content-sized — `heightIn(min = …)` and no fixed height anywhere, because at 200%
 * text scale these two lines become five (`DESIGN.md` §11).
 */
@Composable
private fun RecoveryRow(
    title: String,
    body: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = palette()
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = AvSpacing.Component.rowMinHeight.dp)
            .background(colours.surfaceSunken.c(), RoundedCornerShape(AvRadius.row.dp))
            .border(1.dp, colours.edgeSubtle.c(), RoundedCornerShape(AvRadius.row.dp))
            .pressable(onClick = onClick)
            .padding(
                horizontal = AvSpacing.Component.rowPaddingX.dp,
                vertical = AvSpacing.Component.rowPaddingY.dp,
            ),
    ) {
        VaultText(text = title, token = AvType.uiLarge, colour = colours.ink.c())
        Gap(AvSpacing.Scale.xxs)
        VaultText(text = body, token = AvType.uiSmall, colour = colours.inkDim.c())
    }
}
