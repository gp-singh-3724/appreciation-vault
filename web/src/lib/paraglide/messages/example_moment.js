/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Example_MomentInputs */

const en_example_moment = /** @type {(inputs: Example_MomentInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`At Nani’s funeral you said the thing everyone was thinking, and you said it kindly. I have thought about that a lot since.`)
};

const hi_example_moment = /** @type {(inputs: Example_MomentInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`नानी के अंतिम संस्कार पर जो बात सबके मन में थी, वह आपने कही — और बहुत नरमी से कही। उसके बाद से वह बात अक्सर याद आती है।`)
};

/**
* | output |
* | --- |
* | "At Nani’s funeral you said the thing everyone was thinking, and you said it kindly. I have thought about that a lot since." |
*
* @param {Example_MomentInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const example_moment = /** @type {((inputs?: Example_MomentInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Example_MomentInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_example_moment(inputs)
	return en_example_moment(inputs)
});