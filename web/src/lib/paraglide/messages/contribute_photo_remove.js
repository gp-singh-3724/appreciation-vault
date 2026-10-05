/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Photo_RemoveInputs */

const en_contribute_photo_remove = /** @type {(inputs: Contribute_Photo_RemoveInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Remove the photo`)
};

const hi_contribute_photo_remove = /** @type {(inputs: Contribute_Photo_RemoveInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`फ़ोटो हटाइए`)
};

/**
* | output |
* | --- |
* | "Remove the photo" |
*
* @param {Contribute_Photo_RemoveInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_photo_remove = /** @type {((inputs?: Contribute_Photo_RemoveInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Photo_RemoveInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_photo_remove(inputs)
	return en_contribute_photo_remove(inputs)
});