/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Name_LabelInputs */

const en_contribute_name_label = /** @type {(inputs: Contribute_Name_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Your name`)
};

const hi_contribute_name_label = /** @type {(inputs: Contribute_Name_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपका नाम`)
};

/**
* | output |
* | --- |
* | "Your name" |
*
* @param {Contribute_Name_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_name_label = /** @type {((inputs?: Contribute_Name_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Name_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_name_label(inputs)
	return en_contribute_name_label(inputs)
});