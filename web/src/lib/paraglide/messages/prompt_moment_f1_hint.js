/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Moment_F1_HintInputs */

const en_prompt_moment_f1_hint = /** @type {(inputs: Prompt_Moment_F1_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`When was it, and what happened?`)
};

const hi_prompt_moment_f1_hint = /** @type {(inputs: Prompt_Moment_F1_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`कब की बात है, और क्या हुआ?`)
};

/**
* | output |
* | --- |
* | "When was it, and what happened?" |
*
* @param {Prompt_Moment_F1_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_moment_f1_hint = /** @type {((inputs?: Prompt_Moment_F1_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Moment_F1_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_moment_f1_hint(inputs)
	return en_prompt_moment_f1_hint(inputs)
});