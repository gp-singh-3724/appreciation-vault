/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Unnoticed_Strength_F1_HintInputs */

const en_prompt_unnoticed_strength_f1_hint = /** @type {(inputs: Prompt_Unnoticed_Strength_F1_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`One time you saw ${i?.name} do it`)
};

const hi_prompt_unnoticed_strength_f1_hint = /** @type {(inputs: Prompt_Unnoticed_Strength_F1_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`कोई एक मौक़ा जब आपने यह देखा`)
};

/**
* | output |
* | --- |
* | "One time you saw {name} do it" |
*
* @param {Prompt_Unnoticed_Strength_F1_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_unnoticed_strength_f1_hint = /** @type {((inputs: Prompt_Unnoticed_Strength_F1_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Unnoticed_Strength_F1_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_unnoticed_strength_f1_hint(inputs)
	return en_prompt_unnoticed_strength_f1_hint(inputs)
});