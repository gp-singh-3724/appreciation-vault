/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Photo_Wrong_KindInputs */

const en_contribute_photo_wrong_kind = /** @type {(inputs: Contribute_Photo_Wrong_KindInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That file is not a photo.`)
};

const hi_contribute_photo_wrong_kind = /** @type {(inputs: Contribute_Photo_Wrong_KindInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह फ़ाइल फ़ोटो नहीं है।`)
};

/**
* | output |
* | --- |
* | "That file is not a photo." |
*
* @param {Contribute_Photo_Wrong_KindInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_photo_wrong_kind = /** @type {((inputs?: Contribute_Photo_Wrong_KindInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Photo_Wrong_KindInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_photo_wrong_kind(inputs)
	return en_contribute_photo_wrong_kind(inputs)
});