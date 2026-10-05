/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Unnoticed_Strength_F1_LabelInputs */

const en_prompt_unnoticed_strength_f1_label = /** @type {(inputs: Prompt_Unnoticed_Strength_F1_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`When you noticed it`)
};

const hi_prompt_unnoticed_strength_f1_label = /** @type {(inputs: Prompt_Unnoticed_Strength_F1_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपने यह कब देखा`)
};

/**
* | output |
* | --- |
* | "When you noticed it" |
*
* @param {Prompt_Unnoticed_Strength_F1_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_unnoticed_strength_f1_label = /** @type {((inputs?: Prompt_Unnoticed_Strength_F1_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Unnoticed_Strength_F1_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_unnoticed_strength_f1_label(inputs)
	return en_prompt_unnoticed_strength_f1_label(inputs)
});