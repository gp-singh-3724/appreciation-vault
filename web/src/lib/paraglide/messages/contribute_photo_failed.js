/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Photo_FailedInputs */

const en_contribute_photo_failed = /** @type {(inputs: Contribute_Photo_FailedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That photo could not be attached. You can still send your words.`)
};

const hi_contribute_photo_failed = /** @type {(inputs: Contribute_Photo_FailedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह फ़ोटो नहीं जुड़ पाई। आपकी बात फिर भी भेजी जा सकती है।`)
};

/**
* | output |
* | --- |
* | "That photo could not be attached. You can still send your words." |
*
* @param {Contribute_Photo_FailedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_photo_failed = /** @type {((inputs?: Contribute_Photo_FailedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Photo_FailedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_photo_failed(inputs)
	return en_contribute_photo_failed(inputs)
});