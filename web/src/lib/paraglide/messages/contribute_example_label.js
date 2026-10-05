/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Example_LabelInputs */

const en_contribute_example_label = /** @type {(inputs: Contribute_Example_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`For example`)
};

const hi_contribute_example_label = /** @type {(inputs: Contribute_Example_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`उदाहरण के लिए`)
};

/**
* | output |
* | --- |
* | "For example" |
*
* @param {Contribute_Example_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_example_label = /** @type {((inputs?: Contribute_Example_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Example_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_example_label(inputs)
	return en_contribute_example_label(inputs)
});