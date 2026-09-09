/**
 * The card choreography, as pure functions of position. No DOM, no framework.
 *
 * DESIGN.md §3 — "Weight comes from motion, not texture." Everything a card
 * does to read as an object is in here: how far it lifts as it leaves, how the
 * ones underneath sit slightly lower and slightly smaller, how the whole stack
 * gathers at the end. There are no grain bitmaps and no noise overlays anywhere
 * in this feature, on purpose (§3, "no texture images").
 *
 * The geometry matches `design/Main.dc.html`, which is the approved artboard for
 * the reveal. The one deliberate change: the artboard's `"1 of 6"` line is NOT
 * implemented. DESIGN.md §13 is a constitution and it forbids counters
 * outright — "a number turns love into a score." Progress is the physical stack
 * you can see, which is what §7 asks for anyway.
 *
 * WHY IT IS CONTINUOUS. The artboard computes each card from an integer index.
 * Here the whole stack is driven by one spring holding a *fractional* position,
 * so a card is mid-flight while the ones below are still rising into its place.
 * That is what "cards move like paper being moved, not like screens sliding"
 * (§6) actually requires: the stack has to move together.
 *
 * Vertical offsets are emitted as a MULTIPLE of `--av-layout-stack-offset-y`
 * rather than in pixels, so the spacing token stays the source of truth, and the
 * departure lift is a PERCENTAGE of the card's own height because cards are
 * content-sized from the first commit (DESIGN.md §11 — a fixed height clips at
 * 200% text scaling, and Devanagari line boxes are taller than Latin).
 */

/** A card's position, in units the CSS can consume without a second unit system. */
export interface CardTransform {
	/** translateY as a share of the card's own height (departure lift). */
	readonly liftPercent: number;
	/** translateY in multiples of `--av-layout-stack-offset-y` (stack depth). */
	readonly stackOffsets: number;
	readonly rotateDeg: number;
	readonly scale: number;
	readonly opacity: number;
}

/* ── Constants below are geometry taken from design/Main.dc.html. They are not
   colour, type or spacing, none of which may ever be authored outside
   shared/design/*.json. ── */

/** How far a read card lifts away, as a share of its own height. */
const DEPARTURE_LIFT_PERCENT = -22;
const DEPARTURE_ROTATE_DEG = -2.5;
const DEPARTURE_SCALE_DROP = 0.03;

/** Per card of depth, underneath the top one. */
const DEPTH_SCALE_DROP = 0.032;
const DEPTH_OPACITY_DROP = 0.34;

/**
 * The sealed/gathered stack sits tighter than the reading stack: three quarters
 * of the same spacing token rather than a second hardcoded pixel value.
 */
const GATHERED_OFFSET_RATIO = 0.75;
const GATHERED_SCALE_DROP = 0.025;
const GATHERED_OPACITY_DROP = 0.3;
/** A hand-stacked pile is never square. Cycled by depth. */
const GATHERED_ROTATIONS = [0, -1, 1.6, -0.6];

/** How many cards deep the stack stays visible. Beyond this a card is hidden. */
export const VISIBLE_STACK_DEPTH = 3;

function clamp01(value: number): number {
	return value < 0 ? 0 : value > 1 ? 1 : value;
}

function lerp(from: number, to: number, t: number): number {
	return from + (to - from) * t;
}

/**
 * Where a card sits while the reveal is being read.
 *
 * @param distance `cardIndex - position`. Negative: already read, on its way
 * out. Zero: the card being read. Positive: still in the stack underneath.
 */
export function readingTransform(distance: number): CardTransform {
	if (distance < 0) {
		const t = clamp01(-distance);
		return {
			liftPercent: DEPARTURE_LIFT_PERCENT * t,
			stackOffsets: 0,
			rotateDeg: DEPARTURE_ROTATE_DEG * t,
			scale: 1 - DEPARTURE_SCALE_DROP * t,
			opacity: 1 - t
		};
	}

	return {
		liftPercent: 0,
		stackOffsets: distance,
		rotateDeg: 0,
		scale: Math.max(0, 1 - DEPTH_SCALE_DROP * distance),
		opacity:
			distance <= VISIBLE_STACK_DEPTH - 1
				? Math.max(0, 1 - DEPTH_OPACITY_DROP * distance)
				: 0
	};
}

/**
 * Where a card sits in a closed pile — the sealed state before anything is
 * opened, and the shape the stack gathers back into at the end.
 *
 * @param depth 0 is the top of the pile.
 */
export function gatheredTransform(depth: number): CardTransform {
	const clamped = Math.max(0, depth);
	return {
		liftPercent: 0,
		stackOffsets: clamped * GATHERED_OFFSET_RATIO,
		rotateDeg: GATHERED_ROTATIONS[clamped % GATHERED_ROTATIONS.length] ?? 0,
		scale: Math.max(0, 1 - GATHERED_SCALE_DROP * Math.min(clamped, VISIBLE_STACK_DEPTH)),
		opacity: clamped < VISIBLE_STACK_DEPTH ? Math.max(0, 1 - GATHERED_OPACITY_DROP * clamped) : 0
	};
}

export function blendTransform(from: CardTransform, to: CardTransform, t: number): CardTransform {
	const k = clamp01(t);
	return {
		liftPercent: lerp(from.liftPercent, to.liftPercent, k),
		stackOffsets: lerp(from.stackOffsets, to.stackOffsets, k),
		rotateDeg: lerp(from.rotateDeg, to.rotateDeg, k),
		scale: lerp(from.scale, to.scale, k),
		opacity: lerp(from.opacity, to.opacity, k)
	};
}

/**
 * The reduced-motion variant. DESIGN.md §6 — "a cross-fade with held timing,
 * not a disabled feature."
 *
 * NOTHING TRANSLATES, ROTATES OR SCALES. Not the card being read, and not the
 * ones underneath it: a depth card sliding up one place as the reader advances
 * is still movement, and an instantaneous jump is not an acceptable substitute
 * for it either. Every message occupies the same place, and only opacity
 * changes. The pile itself is still drawn — see `CardStack.svelte`, which
 * renders it as motionless silhouettes — so progress is still the physical
 * thing DESIGN.md §7 asks for.
 */
export function crossFadeTransform(distance: number): CardTransform {
	return {
		liftPercent: 0,
		stackOffsets: 0,
		rotateDeg: 0,
		scale: 1,
		opacity: Math.round(distance) === 0 ? 1 : 0
	};
}

/**
 * The whole stack, ready to render. Index 0 is the first message written.
 *
 * `position` is the spring's current fractional position. `gather` runs 0 → 1
 * as the stack settles into the vault at the end (DESIGN.md §7 — "the gift
 * becoming the thing you keep").
 */
export function stackTransforms(
	count: number,
	position: number,
	options: { readonly gather?: number; readonly crossFade?: boolean } = {}
): CardTransform[] {
	const gather = clamp01(options.gather ?? 0);
	const transforms: CardTransform[] = [];

	for (let index = 0; index < count; index += 1) {
		const distance = index - position;

		if (options.crossFade) {
			// The gather is a movement, so the reduced variant has none of it.
			transforms.push(crossFadeTransform(distance));
			continue;
		}

		const moving = readingTransform(distance);
		transforms.push(gather > 0 ? blendTransform(moving, gatheredTransform(index), gather) : moving);
	}

	return transforms;
}

/**
 * The CSS for one card. `--av-layout-stack-offset-y` is referenced rather than
 * resolved, so the spacing token still owns the number at paint time.
 */
export function transformStyle(transform: CardTransform, zIndex: number): string {
	const y = `calc(${transform.liftPercent.toFixed(3)}% + var(--av-layout-stack-offset-y) * ${transform.stackOffsets.toFixed(4)})`;
	return [
		`transform: translate3d(0, ${y}, 0) rotate(${transform.rotateDeg.toFixed(3)}deg) scale(${transform.scale.toFixed(4)})`,
		`opacity: ${transform.opacity.toFixed(3)}`,
		`z-index: ${zIndex}`,
		`pointer-events: ${transform.opacity > 0.99 ? 'auto' : 'none'}`
	].join('; ');
}
