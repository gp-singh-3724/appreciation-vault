/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Roster_Add_Someone_You_AskedInputs */

const en_organizer_roster_add_someone_you_asked = /** @type {(inputs: Organizer_Roster_Add_Someone_You_AskedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Add someone you asked`)
};

/** @type {(inputs: Organizer_Roster_Add_Someone_You_AskedInputs) => LocalizedString} */
const hi_organizer_roster_add_someone_you_asked = en_organizer_roster_add_someone_you_asked;

/**
* | output |
* | --- |
* | "Add someone you asked" |
*
* @param {Organizer_Roster_Add_Someone_You_AskedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_roster_add_someone_you_asked = /** @type {((inputs?: Organizer_Roster_Add_Someone_You_AskedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Roster_Add_Someone_You_AskedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_roster_add_someone_you_asked(inputs)
	return en_organizer_roster_add_someone_you_asked(inputs)
});