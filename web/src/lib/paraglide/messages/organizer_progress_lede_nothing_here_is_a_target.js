/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Lede_Nothing_Here_Is_A_TargetInputs */

const en_organizer_progress_lede_nothing_here_is_a_target = /** @type {(inputs: Organizer_Progress_Lede_Nothing_Here_Is_A_TargetInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Nothing here is a target. People write when something comes back to them, which is usually not the day you asked.`)
};

/** @type {(inputs: Organizer_Progress_Lede_Nothing_Here_Is_A_TargetInputs) => LocalizedString} */
const hi_organizer_progress_lede_nothing_here_is_a_target = en_organizer_progress_lede_nothing_here_is_a_target;

/**
* | output |
* | --- |
* | "Nothing here is a target. People write when something comes back to them, which is usually not the day you asked." |
*
* @param {Organizer_Progress_Lede_Nothing_Here_Is_A_TargetInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_lede_nothing_here_is_a_target = /** @type {((inputs?: Organizer_Progress_Lede_Nothing_Here_Is_A_TargetInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Lede_Nothing_Here_Is_A_TargetInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_lede_nothing_here_is_a_target(inputs)
	return en_organizer_progress_lede_nothing_here_is_a_target(inputs)
});