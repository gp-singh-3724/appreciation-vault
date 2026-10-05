/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Said_F1_HintInputs */

const en_prompt_said_f1_hint = /** @type {(inputs: Prompt_Said_F1_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`As close to those words as you can remember`)
};

const hi_prompt_said_f1_hint = /** @type {(inputs: Prompt_Said_F1_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`जितना याद हो, उन्हीं शब्दों में`)
};

/**
* | output |
* | --- |
* | "As close to those words as you can remember" |
*
* @param {Prompt_Said_F1_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_said_f1_hint = /** @type {((inputs?: Prompt_Said_F1_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Said_F1_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_said_f1_hint(inputs)
	return en_prompt_said_f1_hint(inputs)
});