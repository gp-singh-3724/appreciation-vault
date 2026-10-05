/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Showed_Up_F1_HintInputs */

const en_prompt_showed_up_f1_hint = /** @type {(inputs: Prompt_Showed_Up_F1_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Where were you, and what did ${i?.name} do?`)
};

const hi_prompt_showed_up_f1_hint = /** @type {(inputs: Prompt_Showed_Up_F1_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`यह कहाँ की बात है, और ${i?.name} ने क्या किया?`)
};

/**
* | output |
* | --- |
* | "Where were you, and what did {name} do?" |
*
* @param {Prompt_Showed_Up_F1_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_showed_up_f1_hint = /** @type {((inputs: Prompt_Showed_Up_F1_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Showed_Up_F1_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_showed_up_f1_hint(inputs)
	return en_prompt_showed_up_f1_hint(inputs)
});