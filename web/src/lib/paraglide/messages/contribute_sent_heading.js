/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Sent_HeadingInputs */

const en_contribute_sent_heading = /** @type {(inputs: Contribute_Sent_HeadingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`It is with ${i?.name} now`)
};

const hi_contribute_sent_heading = /** @type {(inputs: Contribute_Sent_HeadingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`आपकी बात ${i?.name} तक पहुँच गई`)
};

/**
* | output |
* | --- |
* | "It is with {name} now" |
*
* @param {Contribute_Sent_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_sent_heading = /** @type {((inputs: Contribute_Sent_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Sent_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_sent_heading(inputs)
	return en_contribute_sent_heading(inputs)
});