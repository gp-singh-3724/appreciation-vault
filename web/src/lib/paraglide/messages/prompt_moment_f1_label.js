/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Prompt_Moment_F1_LabelInputs */

const en_prompt_moment_f1_label = /** @type {(inputs: Prompt_Moment_F1_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The moment`)
};

const hi_prompt_moment_f1_label = /** @type {(inputs: Prompt_Moment_F1_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`वह पल`)
};

/**
* | output |
* | --- |
* | "The moment" |
*
* @param {Prompt_Moment_F1_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const prompt_moment_f1_label = /** @type {((inputs?: Prompt_Moment_F1_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Prompt_Moment_F1_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_prompt_moment_f1_label(inputs)
	return en_prompt_moment_f1_label(inputs)
});