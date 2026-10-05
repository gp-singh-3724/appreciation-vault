/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_NoscriptInputs */

const en_reveal_noscript = /** @type {(inputs: Reveal_NoscriptInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This page needs JavaScript to open. Nothing has been lost — the messages are still here.`)
};

const hi_reveal_noscript = /** @type {(inputs: Reveal_NoscriptInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह पन्ना खोलने के लिए JavaScript चाहिए। कुछ भी खोया नहीं है — संदेश यहीं हैं।`)
};

/**
* | output |
* | --- |
* | "This page needs JavaScript to open. Nothing has been lost — the messages are still here." |
*
* @param {Reveal_NoscriptInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_noscript = /** @type {((inputs?: Reveal_NoscriptInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_NoscriptInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_noscript(inputs)
	return en_reveal_noscript(inputs)
});