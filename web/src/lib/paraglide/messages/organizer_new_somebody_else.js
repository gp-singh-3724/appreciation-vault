/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Somebody_ElseInputs */

const en_organizer_new_somebody_else = /** @type {(inputs: Organizer_New_Somebody_ElseInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Somebody else`)
};

/** @type {(inputs: Organizer_New_Somebody_ElseInputs) => LocalizedString} */
const hi_organizer_new_somebody_else = en_organizer_new_somebody_else;

/**
* | output |
* | --- |
* | "Somebody else" |
*
* @param {Organizer_New_Somebody_ElseInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_somebody_else = /** @type {((inputs?: Organizer_New_Somebody_ElseInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Somebody_ElseInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_somebody_else(inputs)
	return en_organizer_new_somebody_else(inputs)
});