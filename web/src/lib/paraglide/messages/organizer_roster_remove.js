/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Roster_RemoveInputs */

const en_organizer_roster_remove = /** @type {(inputs: Organizer_Roster_RemoveInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Remove`)
};

/** @type {(inputs: Organizer_Roster_RemoveInputs) => LocalizedString} */
const hi_organizer_roster_remove = en_organizer_roster_remove;

/**
* | output |
* | --- |
* | "Remove" |
*
* @param {Organizer_Roster_RemoveInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_roster_remove = /** @type {((inputs?: Organizer_Roster_RemoveInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Roster_RemoveInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_roster_remove(inputs)
	return en_organizer_roster_remove(inputs)
});