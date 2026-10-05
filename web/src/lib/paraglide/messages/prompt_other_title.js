/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Other_TitleInputs */

const en_prompt_other_title = /** @type {(inputs: Prompt_Other_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Something else`)
};

const hi_prompt_other_title = /** @type {(inputs: Prompt_Other_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`कुछ और`)
};

/**
* | output |
* | --- |
* | "Something else" |
*
* @param {Prompt_Other_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_other_title = /** @type {((inputs?: Prompt_Other_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Other_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_other_title(inputs)
	return en_prompt_other_title(inputs)
});