/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_SubmitInputs */

const en_contribute_submit = /** @type {(inputs: Contribute_SubmitInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Send to ${i?.name}`)
};

const hi_contribute_submit = /** @type {(inputs: Contribute_SubmitInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} को भेजिए`)
};

/**
* | output |
* | --- |
* | "Send to {name}" |
*
* @param {Contribute_SubmitInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_submit = /** @type {((inputs: Contribute_SubmitInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_SubmitInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_submit(inputs)
	return en_contribute_submit(inputs)
});