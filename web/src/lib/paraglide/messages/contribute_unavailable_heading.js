/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Unavailable_HeadingInputs */

const en_contribute_unavailable_heading = /** @type {(inputs: Contribute_Unavailable_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Something is not working right now`)
};

const hi_contribute_unavailable_heading = /** @type {(inputs: Contribute_Unavailable_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अभी कुछ ठीक से काम नहीं कर रहा`)
};

/**
* | output |
* | --- |
* | "Something is not working right now" |
*
* @param {Contribute_Unavailable_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_unavailable_heading = /** @type {((inputs?: Contribute_Unavailable_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Unavailable_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_unavailable_heading(inputs)
	return en_contribute_unavailable_heading(inputs)
});