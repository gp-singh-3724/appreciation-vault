/**
 * The motion layer. Physics and choreography only — no product copy, no
 * component, no colour.
 *
 * DESIGN.md §12: motion is authored once as physics in
 * `shared/design/motion.json` and emitted to each platform by the generator.
 * Nothing under here re-authors a spring, and nothing hand-tunes one.
 */

export {
	readMotionTokens,
	resolveIntensity,
	resetMotionTokenCache,
	CEREMONY_INTENSITIES,
	type CeremonyIntensity,
	type CeremonyTiming,
	type MotionTokens,
	type ReducedTiming,
	type SpringName,
	type SpringParams
} from './tokens';

export { planForIntensity, planForOccasion, type CeremonyPlan, type PlanOptions } from './ceremony';

export {
	blendTransform,
	crossFadeTransform,
	gatheredTransform,
	readingTransform,
	stackTransforms,
	transformStyle,
	VISIBLE_STACK_DEPTH,
	type CardTransform
} from './choreography';

export { hapticForIntensity, softImpact, type HapticStyle } from './haptics';
export { isEnabled as soundEnabled, playSettle, setEnabled as setSoundEnabled, soundOffered } from './sound';
export { prefersReducedMotion, reducedMotionNow } from './reduced-motion';
