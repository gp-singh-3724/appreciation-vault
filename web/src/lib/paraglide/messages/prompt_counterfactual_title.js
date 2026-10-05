/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Counterfactual_TitleInputs */

const en_prompt_counterfactual_title = /** @type {(inputs: Prompt_Counterfactual_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Something that would have gone worse without ${i?.name}`)
};

const hi_prompt_counterfactual_title = /** @type {(inputs: Prompt_Counterfactual_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`कोई बात जो ${i?.name} के बिना और मुश्किल हो जाती`)
};

/**
* | output |
* | --- |
* | "Something that would have gone worse without {name}" |
*
* @param {Prompt_Counterfactual_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_counterfactual_title = /** @type {((inputs: Prompt_Counterfactual_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Counterfactual_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_counterfactual_title(inputs)
	return en_prompt_counterfactual_title(inputs)
});