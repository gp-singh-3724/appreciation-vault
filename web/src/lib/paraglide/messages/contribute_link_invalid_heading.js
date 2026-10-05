/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Link_Invalid_HeadingInputs */

const en_contribute_link_invalid_heading = /** @type {(inputs: Contribute_Link_Invalid_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This link is no longer open`)
};

const hi_contribute_link_invalid_heading = /** @type {(inputs: Contribute_Link_Invalid_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह लिंक अब खुला नहीं है`)
};

/**
* | output |
* | --- |
* | "This link is no longer open" |
*
* @param {Contribute_Link_Invalid_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_link_invalid_heading = /** @type {((inputs?: Contribute_Link_Invalid_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Link_Invalid_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_link_invalid_heading(inputs)
	return en_contribute_link_invalid_heading(inputs)
});