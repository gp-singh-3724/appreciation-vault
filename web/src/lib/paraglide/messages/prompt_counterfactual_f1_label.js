/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Counterfactual_F1_LabelInputs */

const en_prompt_counterfactual_f1_label = /** @type {(inputs: Prompt_Counterfactual_F1_LabelInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`What ${i?.name} did`)
};

const hi_prompt_counterfactual_f1_label = /** @type {(inputs: Prompt_Counterfactual_F1_LabelInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} ने क्या किया`)
};

/**
* | output |
* | --- |
* | "What {name} did" |
*
* @param {Prompt_Counterfactual_F1_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_counterfactual_f1_label = /** @type {((inputs: Prompt_Counterfactual_F1_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Counterfactual_F1_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_counterfactual_f1_label(inputs)
	return en_prompt_counterfactual_f1_label(inputs)
});