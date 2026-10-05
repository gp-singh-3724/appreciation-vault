/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Showed_Up_F1_LabelInputs */

const en_prompt_showed_up_f1_label = /** @type {(inputs: Prompt_Showed_Up_F1_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`What happened`)
};

const hi_prompt_showed_up_f1_label = /** @type {(inputs: Prompt_Showed_Up_F1_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`क्या हुआ`)
};

/**
* | output |
* | --- |
* | "What happened" |
*
* @param {Prompt_Showed_Up_F1_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_showed_up_f1_label = /** @type {((inputs?: Prompt_Showed_Up_F1_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Showed_Up_F1_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_showed_up_f1_label(inputs)
	return en_prompt_showed_up_f1_label(inputs)
});