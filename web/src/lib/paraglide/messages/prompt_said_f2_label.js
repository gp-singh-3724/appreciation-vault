/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Said_F2_LabelInputs */

const en_prompt_said_f2_label = /** @type {(inputs: Prompt_Said_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`When it was said, and why it mattered`)
};

const hi_prompt_said_f2_label = /** @type {(inputs: Prompt_Said_F2_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह बात कब कही गई, और क्यों मायने रखती है`)
};

/**
* | output |
* | --- |
* | "When it was said, and why it mattered" |
*
* @param {Prompt_Said_F2_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_said_f2_label = /** @type {((inputs?: Prompt_Said_F2_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Said_F2_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_said_f2_label(inputs)
	return en_prompt_said_f2_label(inputs)
});