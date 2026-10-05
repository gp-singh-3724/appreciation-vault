/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Label_Their_PhotoInputs */

const en_organizer_new_label_their_photo = /** @type {(inputs: Organizer_New_Label_Their_PhotoInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Their photo`)
};

/** @type {(inputs: Organizer_New_Label_Their_PhotoInputs) => LocalizedString} */
const hi_organizer_new_label_their_photo = en_organizer_new_label_their_photo;

/**
* | output |
* | --- |
* | "Their photo" |
*
* @param {Organizer_New_Label_Their_PhotoInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_label_their_photo = /** @type {((inputs?: Organizer_New_Label_Their_PhotoInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Label_Their_PhotoInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_label_their_photo(inputs)
	return en_organizer_new_label_their_photo(inputs)
});