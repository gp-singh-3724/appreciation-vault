/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_For_NameInputs */

const en_contribute_for_name = /** @type {(inputs: Contribute_For_NameInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`You are writing for ${i?.name}`)
};

const hi_contribute_for_name = /** @type {(inputs: Contribute_For_NameInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`आप ${i?.name} के लिए लिख रहे हैं`)
};

/**
* | output |
* | --- |
* | "You are writing for {name}" |
*
* @param {Contribute_For_NameInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_for_name = /** @type {((inputs: Contribute_For_NameInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_For_NameInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_for_name(inputs)
	return en_contribute_for_name(inputs)
});