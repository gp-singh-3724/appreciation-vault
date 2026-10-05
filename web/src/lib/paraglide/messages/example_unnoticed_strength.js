/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Example_Unnoticed_StrengthInputs */

const en_example_unnoticed_strength = /** @type {(inputs: Example_Unnoticed_StrengthInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`You remember what people tell you. Not the big things — the small ones. My sister’s name. The exam I was dreading. You asked me how it went a month later.`)
};

const hi_example_unnoticed_strength = /** @type {(inputs: Example_Unnoticed_StrengthInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`लोग जो बताते हैं, वह आपको याद रह जाता है। बड़ी बातें नहीं — छोटी वाली। मेरी बहन का नाम। वह इम्तिहान जिसका मुझे डर था। एक महीने बाद आपने पूछा था कि वह कैसा गया।`)
};

/**
* | output |
* | --- |
* | "You remember what people tell you. Not the big things — the small ones. My sister’s name. The exam I was dreading. You asked me how it went a month later." |
*
* @param {Example_Unnoticed_StrengthInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const example_unnoticed_strength = /** @type {((inputs?: Example_Unnoticed_StrengthInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Example_Unnoticed_StrengthInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_example_unnoticed_strength(inputs)
	return en_example_unnoticed_strength(inputs)
});