/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_A_BirthdayInputs */

const en_organizer_new_a_birthday = /** @type {(inputs: Organizer_New_A_BirthdayInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`A birthday`)
};

/** @type {(inputs: Organizer_New_A_BirthdayInputs) => LocalizedString} */
const hi_organizer_new_a_birthday = en_organizer_new_a_birthday;

/**
* | output |
* | --- |
* | "A birthday" |
*
* @param {Organizer_New_A_BirthdayInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_a_birthday = /** @type {((inputs?: Organizer_New_A_BirthdayInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_A_BirthdayInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_a_birthday(inputs)
	return en_organizer_new_a_birthday(inputs)
});