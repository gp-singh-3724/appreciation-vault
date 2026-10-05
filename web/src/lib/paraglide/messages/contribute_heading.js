/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_HeadingInputs */

const en_contribute_heading = /** @type {(inputs: Contribute_HeadingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Write something for ${i?.name}`)
};

const hi_contribute_heading = /** @type {(inputs: Contribute_HeadingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} के लिए कुछ लिखिए`)
};

/**
* | output |
* | --- |
* | "Write something for {name}" |
*
* @param {Contribute_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_heading = /** @type {((inputs: Contribute_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_heading(inputs)
	return en_contribute_heading(inputs)
});