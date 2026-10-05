/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Prompt_Showed_Up_TitleInputs */

const en_prompt_showed_up_title = /** @type {(inputs: Prompt_Showed_Up_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`A time ${i?.name} showed up for you`)
};

const hi_prompt_showed_up_title = /** @type {(inputs: Prompt_Showed_Up_TitleInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`जब ${i?.name} ने आपका साथ दिया`)
};

/**
* | output |
* | --- |
* | "A time {name} showed up for you" |
*
* @param {Prompt_Showed_Up_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_showed_up_title = /** @type {((inputs: Prompt_Showed_Up_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Showed_Up_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_showed_up_title(inputs)
	return en_prompt_showed_up_title(inputs)
});