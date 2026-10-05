/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Photo_AddInputs */

const en_contribute_photo_add = /** @type {(inputs: Contribute_Photo_AddInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Add a photo`)
};

const hi_contribute_photo_add = /** @type {(inputs: Contribute_Photo_AddInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`फ़ोटो जोड़िए`)
};

/**
* | output |
* | --- |
* | "Add a photo" |
*
* @param {Contribute_Photo_AddInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_photo_add = /** @type {((inputs?: Contribute_Photo_AddInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Photo_AddInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_photo_add(inputs)
	return en_contribute_photo_add(inputs)
});