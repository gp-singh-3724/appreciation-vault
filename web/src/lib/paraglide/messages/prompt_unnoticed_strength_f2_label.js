/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Unnoticed_Strength_F2_LabelInputs */

const en_prompt_unnoticed_strength_f2_label = /** @type {(inputs: Prompt_Unnoticed_Strength_F2_LabelInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`What ${i?.name} is good at`)
};

const hi_prompt_unnoticed_strength_f2_label = /** @type {(inputs: Prompt_Unnoticed_Strength_F2_LabelInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`वह ख़ूबी क्या है`)
};

/**
* | output |
* | --- |
* | "What {name} is good at" |
*
* @param {Prompt_Unnoticed_Strength_F2_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_unnoticed_strength_f2_label = /** @type {((inputs: Prompt_Unnoticed_Strength_F2_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Unnoticed_Strength_F2_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_unnoticed_strength_f2_label(inputs)
	return en_prompt_unnoticed_strength_f2_label(inputs)
});