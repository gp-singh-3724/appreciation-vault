/**
 * Reads the generated motion and ceremony tokens off the document.
 *
 * DESIGN.md §12 — `shared/design/*.json` is the only hand-edited design
 * artefact, and `tokens.generated.css` is its committed output. So this module
 * does not restate a single number from it: it *reads* the custom properties at
 * runtime. There is deliberately no table of fallback springs here, because a
 * fallback table is a second source of truth that drifts silently and is
 * exactly what §12's three build gates exist to prevent.
 *
 * When a property is missing (the generator has not run, or a name changed),
 * `readMotionTokens()` returns `null` and the caller falls back to the REDUCED
 * choreography — a cross-fade with held timing. Degrading toward the accessible
 * path is safe; inventing physics is not.
 *
 * Motion is authored once as physics `{mass, stiffness, dampingRatio}` and
 * emitted three ways (DESIGN.md §12). The `--av-spring-*` properties carry the
 * *svelte/motion* parameterisation, which is a different normalisation from the
 * Compose one — the generator converted it. Never eyeball it, never rescale it
 * here; hand it to `Spring` as-is.
 */

import { browser } from '$app/environment';

/** The springs authored in `shared/design/motion.json`. */
export type SpringName =
	| 'cardAdvance'
	| 'cardSettle'
	| 'sheet'
	| 'microTap'
	| 'ceremonyRise'
	| 'ceremonySettle';

/** DESIGN.md §7.1 — ceremony intensity is a token, not a hardcoded flow. */
export type CeremonyIntensity = 'full' | 'gentle' | 'none';

export const CEREMONY_INTENSITIES: readonly CeremonyIntensity[] = ['full', 'gentle', 'none'];

/** svelte/motion `Spring` parameters, straight from the generated tokens. */
export interface SpringParams {
	readonly stiffness: number;
	readonly damping: number;
}

export interface ReducedTiming {
	/** How long the cross-fade takes. */
	readonly crossFadeMs: number;
	/**
	 * The held beat that keeps the reduced variant an occasion rather than a
	 * disabled feature (`motion.json` → `reduced.keepHeldPause`).
	 */
	readonly holdMs: number;
}

export interface CeremonyTiming {
	readonly heldPauseMs: number;
	readonly perCardPauseMs: number;
}

export interface MotionTokens {
	readonly springs: Readonly<Record<SpringName, SpringParams>>;
	readonly reduced: ReducedTiming;
	readonly ceremony: Readonly<Record<CeremonyIntensity, CeremonyTiming>>;
	readonly defaultIntensity: CeremonyIntensity;
}

/** `ceremonyRise` → `ceremony-rise`, which is how the generator names them. */
function kebab(name: string): string {
	return name.replace(/[A-Z]/g, (c) => `-${c.toLowerCase()}`);
}

function raw(style: CSSStyleDeclaration, property: string): string {
	return style.getPropertyValue(property).trim();
}

function readNumber(style: CSSStyleDeclaration, property: string): number | null {
	const value = raw(style, property);
	if (value === '') return null;
	const parsed = Number.parseFloat(value);
	return Number.isFinite(parsed) ? parsed : null;
}

/** Durations are emitted with a unit (`381ms`, and `0ms` for the null pauses). */
function readMs(style: CSSStyleDeclaration, property: string): number | null {
	const value = raw(style, property);
	if (value === '') return null;
	const parsed = Number.parseFloat(value);
	if (!Number.isFinite(parsed)) return null;
	return value.endsWith('ms') ? parsed : value.endsWith('s') ? parsed * 1000 : parsed;
}

/** Enum-ish tokens are emitted as CSS strings, so they arrive quoted. */
function readString(style: CSSStyleDeclaration, property: string): string | null {
	const value = raw(style, property);
	if (value === '') return null;
	return value.replace(/^['"]|['"]$/g, '');
}

function readSpring(style: CSSStyleDeclaration, name: SpringName): SpringParams | null {
	const base = `--av-spring-${kebab(name)}`;
	const stiffness = readNumber(style, `${base}-stiffness`);
	const damping = readNumber(style, `${base}-damping`);
	if (stiffness === null || damping === null) return null;
	return { stiffness, damping };
}

function readCeremony(style: CSSStyleDeclaration, intensity: CeremonyIntensity): CeremonyTiming | null {
	const heldPauseMs = readMs(style, `--av-ceremony-${intensity}-held-pause`);
	const perCardPauseMs = readMs(style, `--av-ceremony-${intensity}-per-card-pause`);
	if (heldPauseMs === null || perCardPauseMs === null) return null;
	return { heldPauseMs, perCardPauseMs };
}

function isIntensity(value: string | null): value is CeremonyIntensity {
	return value !== null && (CEREMONY_INTENSITIES as readonly string[]).includes(value);
}

const SPRING_NAMES: readonly SpringName[] = [
	'cardAdvance',
	'cardSettle',
	'sheet',
	'microTap',
	'ceremonyRise',
	'ceremonySettle'
];

let cached: MotionTokens | null | undefined;

/**
 * Reads every motion token off `:root` once per document. Returns `null` on the
 * server (there is nothing to animate before hydration) and whenever the
 * generated stylesheet is incomplete.
 */
export function readMotionTokens(): MotionTokens | null {
	if (cached !== undefined) return cached;
	if (!browser) return null;

	const style = getComputedStyle(document.documentElement);

	const springs = {} as Record<SpringName, SpringParams>;
	for (const name of SPRING_NAMES) {
		const spring = readSpring(style, name);
		if (spring === null) return (cached = null);
		springs[name] = spring;
	}

	const crossFadeMs = readMs(style, '--av-reduced-cross-fade');
	const holdMs = readMs(style, '--av-reduced-hold');
	if (crossFadeMs === null || holdMs === null) return (cached = null);

	const ceremony = {} as Record<CeremonyIntensity, CeremonyTiming>;
	for (const intensity of CEREMONY_INTENSITIES) {
		const timing = readCeremony(style, intensity);
		if (timing === null) return (cached = null);
		ceremony[intensity] = timing;
	}

	const defaultIntensity = readString(style, '--av-ceremony-default');
	if (!isIntensity(defaultIntensity)) return (cached = null);

	return (cached = { springs, reduced: { crossFadeMs, holdMs }, ceremony, defaultIntensity });
}

/**
 * DESIGN.md §7.1 — the occasion decides the intensity, and that mapping is a
 * token (`--av-ceremony-occasion-*`), not a `switch` in this file. Birthday is
 * `full` and covers all of v1; Stage 2's "someone going through a hard time"
 * already resolves to `gentle` through the same lookup, with nothing here to
 * change.
 *
 * `occasion` arrives in the database's shape (`^[a-z][a-z0-9_]{1,31}$`, e.g.
 * `hard_time`); the generator emits kebab-case custom properties.
 */
export function resolveIntensity(occasion: string): CeremonyIntensity {
	if (!browser) return 'none';

	const style = getComputedStyle(document.documentElement);
	const property = `--av-ceremony-occasion-${occasion.replace(/_/g, '-')}`;
	const mapped = readString(style, property);
	if (isIntensity(mapped)) return mapped;

	const fallback = readString(style, '--av-ceremony-default');
	return isIntensity(fallback) ? fallback : 'none';
}

/** Test seam: `readMotionTokens` memoises per document. */
export function resetMotionTokenCache(): void {
	cached = undefined;
}
