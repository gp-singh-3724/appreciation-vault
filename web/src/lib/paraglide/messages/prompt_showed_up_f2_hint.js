/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Showed_Up_F2_HintInputs */

const en_prompt_showed_up_f2_hint = /** @type {(inputs: Prompt_Showed_Up_F2_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`What would you want ${i?.name} to know about it now?`)
};

const hi_prompt_showed_up_f2_hint = /** @type {(inputs: Prompt_Showed_Up_F2_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`आज ${i?.name} को इसके बारे में क्या पता होना चाहिए?`)
};

/**
* | output |
* | --- |
* | "What would you want {name} to know about it now?" |
*
* @param {Prompt_Showed_Up_F2_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_showed_up_f2_hint = /** @type {((inputs: Prompt_Showed_Up_F2_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Showed_Up_F2_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_showed_up_f2_hint(inputs)
	return en_prompt_showed_up_f2_hint(inputs)
});