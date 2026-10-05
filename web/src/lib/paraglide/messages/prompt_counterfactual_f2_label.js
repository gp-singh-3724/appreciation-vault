/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Counterfactual_F2_LabelInputs */

const en_prompt_counterfactual_f2_label = /** @type {(inputs: Prompt_Counterfactual_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`What might have happened otherwise`)
};

const hi_prompt_counterfactual_f2_label = /** @type {(inputs: Prompt_Counterfactual_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`इसके बिना क्या हो सकता था`)
};

/**
* | output |
* | --- |
* | "What might have happened otherwise" |
*
* @param {Prompt_Counterfactual_F2_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_counterfactual_f2_label = /** @type {((inputs?: Prompt_Counterfactual_F2_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Counterfactual_F2_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_counterfactual_f2_label(inputs)
	return en_prompt_counterfactual_f2_label(inputs)
});