/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Other_F2_LabelInputs */

const en_prompt_other_f2_label = /** @type {(inputs: Prompt_Other_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Why it mattered`)
};

const hi_prompt_other_f2_label = /** @type {(inputs: Prompt_Other_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह क्यों मायने रखता है`)
};

/**
* | output |
* | --- |
* | "Why it mattered" |
*
* @param {Prompt_Other_F2_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_other_f2_label = /** @type {((inputs?: Prompt_Other_F2_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Other_F2_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_other_f2_label(inputs)
	return en_prompt_other_f2_label(inputs)
});