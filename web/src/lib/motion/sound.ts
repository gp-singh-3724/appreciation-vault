/**
 * Sound for the reveal. DESIGN.md §7 — "Sound is opt-in, off by default. A
 * reveal may be opened on a train."
 *
 * Three rules follow, and all three are enforced here rather than in a
 * component:
 *
 * 1. OFF BY DEFAULT, ALWAYS. `isEnabled()` starts false. Nothing turns it on
 *    except the reader touching the control, and the preference is stored on
 *    the device only.
 * 2. `soundOptIn` in `ceremony.json` is a CEILING, not a setting. At `gentle`
 *    and `none` it is false, so the control is not even offered — a reveal for
 *    someone going through a hard time does not get to make a noise.
 * 3. NOTHING IS FETCHED. A synthesised tone, so there is no audio asset, no
 *    request on a bad 3am connection, and nothing to fail silently.
 *
 * Synthesis, not a sample, also keeps this honest about §3: the sound is a soft
 * struck tone that decays, matching a card coming to rest. It is not a chime,
 * a fanfare or anything that would read as a notification.
 */

import { browser } from '$app/environment';
import type { CeremonyIntensity } from './tokens';

const STORAGE_KEY = 'av_reveal_sound';

/** Hz. Low and warm; a high tone reads as an alert. */
const SETTLE_HZ = 174;
const SETTLE_DECAY_S = 0.55;
/** Quiet on purpose. This plays over a phone speaker in a room with someone in it. */
const SETTLE_PEAK_GAIN = 0.06;

type AudioContextConstructor = typeof AudioContext;

function audioContextConstructor(): AudioContextConstructor | null {
	if (!browser) return null;
	const scope = window as unknown as {
		AudioContext?: AudioContextConstructor;
		webkitAudioContext?: AudioContextConstructor;
	};
	return scope.AudioContext ?? scope.webkitAudioContext ?? null;
}

/**
 * DESIGN.md §7.1 — only `full` may offer sound at all. Mirrors
 * `shared/design/ceremony.json` → `intensities.*.soundOptIn`, which the
 * generator does not emit to CSS.
 */
export function soundOffered(intensity: CeremonyIntensity): boolean {
	return intensity === 'full';
}

export function isEnabled(): boolean {
	if (!browser) return false;
	try {
		return window.localStorage.getItem(STORAGE_KEY) === 'on';
	} catch {
		// Private mode, or storage blocked. Off is the correct answer.
		return false;
	}
}

export function setEnabled(enabled: boolean): void {
	if (!browser) return;
	try {
		window.localStorage.setItem(STORAGE_KEY, enabled ? 'on' : 'off');
	} catch {
		/* The preference not persisting is survivable; failing the reveal is not. */
	}
}

let context: AudioContext | null = null;

function ensureContext(): AudioContext | null {
	if (context) return context;
	const Ctor = audioContextConstructor();
	if (!Ctor) return null;
	try {
		context = new Ctor();
		return context;
	} catch {
		return null;
	}
}

/**
 * A card coming to rest. Silent unless the reader opted in, and silent on any
 * platform that will not give us an audio context without a gesture.
 */
export function playSettle(): void {
	if (!isEnabled()) return;
	const ctx = ensureContext();
	if (!ctx) return;

	try {
		if (ctx.state === 'suspended') void ctx.resume();

		const now = ctx.currentTime;
		const oscillator = ctx.createOscillator();
		const gain = ctx.createGain();

		oscillator.type = 'sine';
		oscillator.frequency.setValueAtTime(SETTLE_HZ, now);

		// Struck, then decaying. No sustain, nothing that rings.
		gain.gain.setValueAtTime(0, now);
		gain.gain.linearRampToValueAtTime(SETTLE_PEAK_GAIN, now + 0.012);
		gain.gain.exponentialRampToValueAtTime(0.0001, now + SETTLE_DECAY_S);

		oscillator.connect(gain).connect(ctx.destination);
		oscillator.start(now);
		oscillator.stop(now + SETTLE_DECAY_S + 0.05);
	} catch {
		/* Never let a decorative tone break the one moment this product exists for. */
	}
}
