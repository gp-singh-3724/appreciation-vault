/**
 * Haptics on settle. DESIGN.md §7 — "Haptics on each settle. Core Haptics on
 * iOS, VibrationEffect on Android. Soft impact."
 *
 * The web has neither of those. All it offers is `navigator.vibrate`, which is
 * absent on iOS Safari entirely and is a blunt on/off motor elsewhere. So this
 * is the *where the platform offers it* case: a very short pulse that reads as a
 * tap when there is a motor, and silence when there is not. It is never a
 * fallback animation and it never becomes a longer buzz to compensate — a buzz
 * on a message from someone's dead mother is worse than nothing.
 *
 * Haptics are NOT suppressed under `prefers-reduced-motion`. That setting is
 * about vestibular symptoms from things moving on screen; a haptic is the one
 * channel that still marks the settle for a reader who has turned the motion
 * off, and DESIGN.md §6 asks the reduced variant to still feel like an occasion.
 */

import { browser } from '$app/environment';

/** Matches `ceremony.json` → `intensities.*.haptic`. */
export type HapticStyle = 'softImpactOnSettle' | 'none';

/** Short enough to read as an impact rather than an alert. */
const SOFT_IMPACT_MS = 12;

function canVibrate(): boolean {
	return browser && typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function';
}

/**
 * Fires the soft impact for a card coming to rest, if the platform has a motor
 * and the ceremony asks for one.
 */
export function softImpact(style: HapticStyle): void {
	if (style !== 'softImpactOnSettle' || !canVibrate()) return;
	try {
		navigator.vibrate(SOFT_IMPACT_MS);
	} catch {
		/* A user-agent may refuse without a prior gesture. Never a reason to fail. */
	}
}

/**
 * The haptic style for an intensity, mirroring `shared/design/ceremony.json`.
 * The generator does not emit this field to CSS (only the two pauses reach
 * `tokens.generated.css`), so the mapping is restated here and nowhere else.
 */
export function hapticForIntensity(intensity: 'full' | 'gentle' | 'none'): HapticStyle {
	return intensity === 'none' ? 'none' : 'softImpactOnSettle';
}
