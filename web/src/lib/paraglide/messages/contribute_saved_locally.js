/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Saved_LocallyInputs */

const en_contribute_saved_locally = /** @type {(inputs: Contribute_Saved_LocallyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Saved on this phone as you write.`)
};

const hi_contribute_saved_locally = /** @type {(inputs: Contribute_Saved_LocallyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आप जो लिख रहे हैं, वह इसी फ़ोन पर सुरक्षित रहता है।`)
};

/**
* | output |
* | --- |
* | "Saved on this phone as you write." |
*
* @param {Contribute_Saved_LocallyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_saved_locally = /** @type {((inputs?: Contribute_Saved_LocallyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Saved_LocallyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_saved_locally(inputs)
	return en_contribute_saved_locally(inputs)
});