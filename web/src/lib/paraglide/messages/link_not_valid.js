/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Link_Not_ValidInputs */

const en_link_not_valid = /** @type {(inputs: Link_Not_ValidInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This link is not valid.`)
};

const hi_link_not_valid = /** @type {(inputs: Link_Not_ValidInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह लिंक मान्य नहीं है।`)
};

/**
* | output |
* | --- |
* | "This link is not valid." |
*
* @param {Link_Not_ValidInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const link_not_valid = /** @type {((inputs?: Link_Not_ValidInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Link_Not_ValidInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_link_not_valid(inputs)
	return en_link_not_valid(inputs)
});