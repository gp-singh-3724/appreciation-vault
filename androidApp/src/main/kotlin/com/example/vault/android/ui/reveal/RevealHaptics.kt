package com.example.vault.android.ui.reveal

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * A card coming to rest, felt rather than heard.
 *
 * `DESIGN.md` §7: *"Haptics on each settle — Core Haptics on iOS, `VibrationEffect` on Android.
 * Soft impact."* The manifest already carries `VIBRATE` for exactly this, with a comment saying it
 * is never used outside the ceremony. This is the only file in the app that uses it.
 *
 * ## Soft, and short
 *
 * `EFFECT_TICK` is the platform's own softest predefined effect, tuned per device by the OEM,
 * which is what "soft impact" means on hardware that varies as much as Android's does. Where a
 * device has no predefined effects (API 26–28) it falls back to a one-shot at a low amplitude —
 * short enough to read as an impact rather than an alert.
 *
 * It never grows to compensate for a weak motor. A buzz on a message from someone's dead mother is
 * worse than nothing.
 *
 * ## Not suppressed by Reduce Motion
 *
 * That setting is about vestibular symptoms caused by things *moving on screen*. A haptic is the
 * one channel that still marks the settle for a reader who has turned the motion off, and
 * `DESIGN.md` §6 asks the reduced variant to still feel like an occasion. Whether haptics happen
 * at all is the ceremony plan's decision (`ceremony.json` → `haptic`), which is `none` only at the
 * `none` intensity.
 */
internal class RevealHaptics(context: Context) {

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager =
                context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    /** Silent on a device with no motor, and silent when the ceremony did not ask for one. */
    fun softImpact(enabled: Boolean) {
        if (!enabled) return
        val motor = vibrator?.takeIf { it.hasVibrator() } ?: return
        runCatching {
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            } else {
                VibrationEffect.createOneShot(SOFT_IMPACT_MS, SOFT_IMPACT_AMPLITUDE)
            }
            motor.vibrate(effect)
        }
    }

    private companion object {
        /** Short enough to read as an impact rather than as an alert. */
        const val SOFT_IMPACT_MS = 12L

        /** Out of 255. Low: this is a tap, not a notification. */
        const val SOFT_IMPACT_AMPLITUDE = 70
    }
}
