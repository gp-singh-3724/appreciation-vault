/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Error_LinkInputs */

const en_contribute_error_link = /** @type {(inputs: Contribute_Error_LinkInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This link has stopped working, and your words were not sent.`)
};

const hi_contribute_error_link = /** @type {(inputs: Contribute_Error_LinkInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह लिंक अब काम नहीं करता, और आपकी बात भेजी नहीं जा सकी।`)
};

/**
* | output |
* | --- |
* | "This link has stopped working, and your words were not sent." |
*
* @param {Contribute_Error_LinkInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_error_link = /** @type {((inputs?: Contribute_Error_LinkInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Error_LinkInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_error_link(inputs)
	return en_contribute_error_link(inputs)
});