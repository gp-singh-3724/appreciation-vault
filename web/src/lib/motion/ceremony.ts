/**
 * The ceremony plan: everything the reveal needs to know about how it should
 * move, resolved from tokens in one place.
 *
 * DESIGN.md §7.1 — "Ceremony intensity is a token, not a hardcoded flow:
 * ceremony.intensity = full | gentle | none. Birthday is full, which covers all
 * of v1. But Stage 2 adds 'someone going through a hard time', and celebratory
 * choreography lands badly there. Parameterising now is nearly free;
 * retrofitting it means rebuilding the most complex animation in the product."
 *
 * So no component in this feature ever asks "is this a birthday". It asks for a
 * plan and follows it. Adding the hard-time occasion is a row in
 * `shared/design/ceremony.json`, and nothing in `web/src` changes.
 *
 * `prefers-reduced-motion` is resolved into the SAME plan object rather than
 * branching around it, so there is no path where the reduced variant is a
 * forgotten afterthought: it is a plan with `crossFade: true` and the held
 * timing preserved (DESIGN.md §6 — "a cross-fade with held timing, not a
 * disabled feature").
 */

import {
	readMotionTokens,
	resolveIntensity,
	type CeremonyIntensity,
	type SpringName,
	type SpringParams
} from './tokens';
import { hapticForIntensity, type HapticStyle } from './haptics';
import { soundOffered } from './sound';

export interface CeremonyPlan {
	readonly intensity: CeremonyIntensity;
	/** The beat before anything happens. Anticipation is most of the ceremony. */
	readonly heldPauseMs: number;
	/**
	 * The minimum beat between one card and the next. It gates how fast the
	 * reveal can be advanced; it is never a delay bolted onto the reader's tap,
	 * because a tap that appears to do nothing reads as a broken screen.
	 */
	readonly perCardPauseMs: number;
	/** A card arriving. Over-damped: weighted and calm, never bouncy (§6). */
	readonly entry: SpringParams;
	/** The stack settling into the vault at the end. */
	readonly settle: SpringParams;
	readonly haptic: HapticStyle;
	/** Whether the sound control is offered at all. Sound is still off by default. */
	readonly soundOffered: boolean;
	/** True when this plan cross-fades instead of moving. */
	readonly crossFade: boolean;
	/** How long the cross-fade takes, when it is the one in use. */
	readonly crossFadeMs: number;
}

/** Mirrors `shared/design/ceremony.json` → `intensities.*.entrySpring`. */
const ENTRY_SPRING: Record<CeremonyIntensity, SpringName> = {
	full: 'ceremonyRise',
	gentle: 'cardAdvance',
	none: 'cardAdvance'
};

/** Mirrors `shared/design/ceremony.json` → `intensities.*.settleSpring`. */
const SETTLE_SPRING: Record<CeremonyIntensity, SpringName> = {
	full: 'ceremonySettle',
	gentle: 'cardSettle',
	none: 'cardSettle'
};

/**
 * The last resort: the generated stylesheet is missing or renamed. Everything
 * still works, it simply does not move — which is the safe direction to fail in,
 * and is loudly different from a half-animated ceremony that nobody notices is
 * wrong. No physics is invented here (DESIGN.md §12).
 */
const STILL: SpringParams = { stiffness: 1, damping: 1 };

export interface PlanOptions {
	/** `window.matchMedia('(prefers-reduced-motion: reduce)').matches`. */
	readonly reducedMotion: boolean;
	/**
	 * Set when the reader has opened this reveal before. The ceremony happens
	 * once (`ceremony.json` → `occasions.revisit`).
	 */
	readonly revisit?: boolean;
}

/**
 * Builds the plan for an occasion. `occasion` is the database's value
 * (`collection.occasion`, e.g. `birthday` or `hard_time`); the occasion →
 * intensity mapping lives in the tokens.
 */
export function planForOccasion(occasion: string, options: PlanOptions): CeremonyPlan {
	return planForIntensity(resolveIntensity(options.revisit ? 'revisit' : occasion), options);
}

export function planForIntensity(
	intensity: CeremonyIntensity,
	options: PlanOptions
): CeremonyPlan {
	const tokens = readMotionTokens();
	const timing = tokens?.ceremony[intensity];
	const reduced = tokens?.reduced;

	const crossFade = options.reducedMotion || tokens === null;

	/*
	 * DESIGN.md §6 and motion.json's `keepHeldPause`. Under Reduce Motion the
	 * held pause is not shortened — it is the entire remaining ceremony. Taking
	 * it away is what turns the reduced variant into a disabled feature.
	 */
	const heldPauseMs = options.reducedMotion
		? Math.max(timing?.heldPauseMs ?? 0, intensity === 'none' ? 0 : (reduced?.holdMs ?? 0))
		: (timing?.heldPauseMs ?? 0);

	return {
		intensity,
		heldPauseMs,
		perCardPauseMs: options.reducedMotion
			? Math.min(timing?.perCardPauseMs ?? 0, reduced?.crossFadeMs ?? 0)
			: (timing?.perCardPauseMs ?? 0),
		entry: tokens?.springs[ENTRY_SPRING[intensity]] ?? STILL,
		settle: tokens?.springs[SETTLE_SPRING[intensity]] ?? STILL,
		haptic: hapticForIntensity(intensity),
		soundOffered: soundOffered(intensity),
		crossFade,
		crossFadeMs: reduced?.crossFadeMs ?? 0
	};
}
