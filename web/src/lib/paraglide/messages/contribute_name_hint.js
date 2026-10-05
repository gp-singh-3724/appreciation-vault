/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Name_HintInputs */

const en_contribute_name_hint = /** @type {(inputs: Contribute_Name_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`So ${i?.name} knows who this is from`)
};

const hi_contribute_name_hint = /** @type {(inputs: Contribute_Name_HintInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`ताकि ${i?.name} को पता चले कि यह किसकी ओर से है`)
};

/**
* | output |
* | --- |
* | "So {name} knows who this is from" |
*
* @param {Contribute_Name_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_name_hint = /** @type {((inputs: Contribute_Name_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Name_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_name_hint(inputs)
	return en_contribute_name_hint(inputs)
});