/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Occasion_UndatedInputs */

const en_contribute_occasion_undated = /** @type {(inputs: Contribute_Occasion_UndatedInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`For ${i?.name}`)
};

const hi_contribute_occasion_undated = /** @type {(inputs: Contribute_Occasion_UndatedInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} के लिए`)
};

/**
* | output |
* | --- |
* | "For {name}" |
*
* @param {Contribute_Occasion_UndatedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_occasion_undated = /** @type {((inputs: Contribute_Occasion_UndatedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Occasion_UndatedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_occasion_undated(inputs)
	return en_contribute_occasion_undated(inputs)
});