/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Error_GenericInputs */

const en_contribute_error_generic = /** @type {(inputs: Contribute_Error_GenericInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That did not send. Your words are still here — try once more.`)
};

const hi_contribute_error_generic = /** @type {(inputs: Contribute_Error_GenericInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह भेजा नहीं जा सका। आपकी बात यहीं सुरक्षित है — एक बार फिर कोशिश कीजिए।`)
};

/**
* | output |
* | --- |
* | "That did not send. Your words are still here — try once more." |
*
* @param {Contribute_Error_GenericInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_error_generic = /** @type {((inputs?: Contribute_Error_GenericInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Error_GenericInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_error_generic(inputs)
	return en_contribute_error_generic(inputs)
});