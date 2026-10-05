/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Photo_HintInputs */

const en_contribute_photo_hint = /** @type {(inputs: Contribute_Photo_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`If you have one. It goes with your words.`)
};

const hi_contribute_photo_hint = /** @type {(inputs: Contribute_Photo_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अगर कोई हो तो। यह आपकी बात के साथ जाएगी।`)
};

/**
* | output |
* | --- |
* | "If you have one. It goes with your words." |
*
* @param {Contribute_Photo_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_photo_hint = /** @type {((inputs?: Contribute_Photo_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Photo_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_photo_hint(inputs)
	return en_contribute_photo_hint(inputs)
});