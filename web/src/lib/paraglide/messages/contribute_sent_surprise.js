/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Sent_SurpriseInputs */

const en_contribute_sent_surprise = /** @type {(inputs: Contribute_Sent_SurpriseInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} does not know yet.`)
};

const hi_contribute_sent_surprise = /** @type {(inputs: Contribute_Sent_SurpriseInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} को अभी इसके बारे में पता नहीं है।`)
};

/**
* | output |
* | --- |
* | "{name} does not know yet." |
*
* @param {Contribute_Sent_SurpriseInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_sent_surprise = /** @type {((inputs: Contribute_Sent_SurpriseInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Sent_SurpriseInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_sent_surprise(inputs)
	return en_contribute_sent_surprise(inputs)
});