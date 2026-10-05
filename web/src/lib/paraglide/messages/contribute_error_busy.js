/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Error_BusyInputs */

const en_contribute_error_busy = /** @type {(inputs: Contribute_Error_BusyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`A lot is arriving at once. Wait a moment and send again.`)
};

const hi_contribute_error_busy = /** @type {(inputs: Contribute_Error_BusyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`एक साथ बहुत कुछ आ रहा है। थोड़ी देर रुककर फिर भेजिए।`)
};

/**
* | output |
* | --- |
* | "A lot is arriving at once. Wait a moment and send again." |
*
* @param {Contribute_Error_BusyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_error_busy = /** @type {((inputs?: Contribute_Error_BusyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Error_BusyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_error_busy(inputs)
	return en_contribute_error_busy(inputs)
});