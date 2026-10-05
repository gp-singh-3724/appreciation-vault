/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Submit_SendingInputs */

const en_contribute_submit_sending = /** @type {(inputs: Contribute_Submit_SendingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Sending…`)
};

const hi_contribute_submit_sending = /** @type {(inputs: Contribute_Submit_SendingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`भेजा जा रहा है…`)
};

/**
* | output |
* | --- |
* | "Sending…" |
*
* @param {Contribute_Submit_SendingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_submit_sending = /** @type {((inputs?: Contribute_Submit_SendingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Submit_SendingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_submit_sending(inputs)
	return en_contribute_submit_sending(inputs)
});