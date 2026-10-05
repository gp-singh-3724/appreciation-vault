/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Unnoticed_Strength_TitleInputs */

const en_prompt_unnoticed_strength_title = /** @type {(inputs: Prompt_Unnoticed_Strength_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Something ${i?.name} is good at without realising it`)
};

const hi_prompt_unnoticed_strength_title = /** @type {(inputs: Prompt_Unnoticed_Strength_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} की कोई ख़ूबी जो उन्हें खुद नहीं दिखती`)
};

/**
* | output |
* | --- |
* | "Something {name} is good at without realising it" |
*
* @param {Prompt_Unnoticed_Strength_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_unnoticed_strength_title = /** @type {((inputs: Prompt_Unnoticed_Strength_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Unnoticed_Strength_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_unnoticed_strength_title(inputs)
	return en_prompt_unnoticed_strength_title(inputs)
});