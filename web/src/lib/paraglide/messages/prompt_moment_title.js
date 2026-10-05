/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Moment_TitleInputs */

const en_prompt_moment_title = /** @type {(inputs: Prompt_Moment_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`A moment with ${i?.name} you still think about`)
};

const hi_prompt_moment_title = /** @type {(inputs: Prompt_Moment_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} के साथ का कोई पल जो आज भी याद आता है`)
};

/**
* | output |
* | --- |
* | "A moment with {name} you still think about" |
*
* @param {Prompt_Moment_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_moment_title = /** @type {((inputs: Prompt_Moment_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Moment_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_moment_title(inputs)
	return en_prompt_moment_title(inputs)
});