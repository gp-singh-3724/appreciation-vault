/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Unnoticed_Strength_F2_HintInputs */

const en_prompt_unnoticed_strength_f2_hint = /** @type {(inputs: Prompt_Unnoticed_Strength_F2_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Say it plainly`)
};

const hi_prompt_unnoticed_strength_f2_hint = /** @type {(inputs: Prompt_Unnoticed_Strength_F2_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`सीधे शब्दों में लिखिए`)
};

/**
* | output |
* | --- |
* | "Say it plainly" |
*
* @param {Prompt_Unnoticed_Strength_F2_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_unnoticed_strength_f2_hint = /** @type {((inputs?: Prompt_Unnoticed_Strength_F2_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Unnoticed_Strength_F2_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_unnoticed_strength_f2_hint(inputs)
	return en_prompt_unnoticed_strength_f2_hint(inputs)
});