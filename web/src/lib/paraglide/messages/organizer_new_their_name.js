/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Their_NameInputs */

const en_organizer_new_their_name = /** @type {(inputs: Organizer_New_Their_NameInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Their name`)
};

/** @type {(inputs: Organizer_New_Their_NameInputs) => LocalizedString} */
const hi_organizer_new_their_name = en_organizer_new_their_name;

/**
* | output |
* | --- |
* | "Their name" |
*
* @param {Organizer_New_Their_NameInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_their_name = /** @type {((inputs?: Organizer_New_Their_NameInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Their_NameInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_their_name(inputs)
	return en_organizer_new_their_name(inputs)
});