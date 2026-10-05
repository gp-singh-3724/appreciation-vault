/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Error_EmptyInputs */

const en_contribute_error_empty = /** @type {(inputs: Contribute_Error_EmptyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Write something in the first box, and this is ready to go.`)
};

const hi_contribute_error_empty = /** @type {(inputs: Contribute_Error_EmptyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`पहले ख़ाने में कुछ लिखिए, फिर यह भेजा जा सकता है।`)
};

/**
* | output |
* | --- |
* | "Write something in the first box, and this is ready to go." |
*
* @param {Contribute_Error_EmptyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_error_empty = /** @type {((inputs?: Contribute_Error_EmptyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Error_EmptyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_error_empty(inputs)
	return en_contribute_error_empty(inputs)
});