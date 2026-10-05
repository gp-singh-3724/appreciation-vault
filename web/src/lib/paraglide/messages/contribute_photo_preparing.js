/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Photo_PreparingInputs */

const en_contribute_photo_preparing = /** @type {(inputs: Contribute_Photo_PreparingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Getting the photo ready…`)
};

const hi_contribute_photo_preparing = /** @type {(inputs: Contribute_Photo_PreparingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`फ़ोटो तैयार की जा रही है…`)
};

/**
* | output |
* | --- |
* | "Getting the photo ready…" |
*
* @param {Contribute_Photo_PreparingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_photo_preparing = /** @type {((inputs?: Contribute_Photo_PreparingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Photo_PreparingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_photo_preparing(inputs)
	return en_contribute_photo_preparing(inputs)
});