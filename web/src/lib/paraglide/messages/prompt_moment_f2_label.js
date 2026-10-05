/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Moment_F2_LabelInputs */

const en_prompt_moment_f2_label = /** @type {(inputs: Prompt_Moment_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Why it stayed with you`)
};

const hi_prompt_moment_f2_label = /** @type {(inputs: Prompt_Moment_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह आपके मन में क्यों रह गया`)
};

/**
* | output |
* | --- |
* | "Why it stayed with you" |
*
* @param {Prompt_Moment_F2_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_moment_f2_label = /** @type {((inputs?: Prompt_Moment_F2_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Moment_F2_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_moment_f2_label(inputs)
	return en_prompt_moment_f2_label(inputs)
});