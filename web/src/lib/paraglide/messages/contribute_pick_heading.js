/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Pick_HeadingInputs */

const en_contribute_pick_heading = /** @type {(inputs: Contribute_Pick_HeadingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`What do you want to tell ${i?.name} about`)
};

const hi_contribute_pick_heading = /** @type {(inputs: Contribute_Pick_HeadingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`आप ${i?.name} के बारे में क्या बताना चाहेंगे`)
};

/**
* | output |
* | --- |
* | "What do you want to tell {name} about" |
*
* @param {Contribute_Pick_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_pick_heading = /** @type {((inputs: Contribute_Pick_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Pick_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_pick_heading(inputs)
	return en_contribute_pick_heading(inputs)
});