/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown>, date: NonNullable<unknown> }} Contribute_Occasion_GenericInputs */

const en_contribute_occasion_generic = /** @type {(inputs: Contribute_Occasion_GenericInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`For ${i?.name}, on ${i?.date}`)
};

const hi_contribute_occasion_generic = /** @type {(inputs: Contribute_Occasion_GenericInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} के लिए — ${i?.date}`)
};

/**
* | output |
* | --- |
* | "For {name}, on {date}" |
*
* @param {Contribute_Occasion_GenericInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_occasion_generic = /** @type {((inputs: Contribute_Occasion_GenericInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Occasion_GenericInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_occasion_generic(inputs)
	return en_contribute_occasion_generic(inputs)
});