/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Said_TitleInputs */

const en_prompt_said_title = /** @type {(inputs: Prompt_Said_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Something ${i?.name} said that stuck with you`)
};

const hi_prompt_said_title = /** @type {(inputs: Prompt_Said_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} की कही कोई बात जो आपके मन में रह गई`)
};

/**
* | output |
* | --- |
* | "Something {name} said that stuck with you" |
*
* @param {Prompt_Said_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_said_title = /** @type {((inputs: Prompt_Said_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Said_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_said_title(inputs)
	return en_prompt_said_title(inputs)
});