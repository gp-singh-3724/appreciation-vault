/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Locale_HiInputs */

const en_locale_hi = /** @type {(inputs: Locale_HiInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`हिन्दी`)
};

const hi_locale_hi = /** @type {(inputs: Locale_HiInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`हिन्दी`)
};

/**
* | output |
* | --- |
* | "हिन्दी" |
*
* @param {Locale_HiInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const locale_hi = /** @type {((inputs?: Locale_HiInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Locale_HiInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_locale_hi(inputs)
	return en_locale_hi(inputs)
});