/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Roster_Placeholder_However_They_Will_Write_TheirInputs */

const en_organizer_roster_placeholder_however_they_will_write_their = /** @type {(inputs: Organizer_Roster_Placeholder_However_They_Will_Write_TheirInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`However they will write their name`)
};

/** @type {(inputs: Organizer_Roster_Placeholder_However_They_Will_Write_TheirInputs) => LocalizedString} */
const hi_organizer_roster_placeholder_however_they_will_write_their = en_organizer_roster_placeholder_however_they_will_write_their;

/**
* | output |
* | --- |
* | "However they will write their name" |
*
* @param {Organizer_Roster_Placeholder_However_They_Will_Write_TheirInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_roster_placeholder_however_they_will_write_their = /** @type {((inputs?: Organizer_Roster_Placeholder_However_They_Will_Write_TheirInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Roster_Placeholder_However_They_Will_Write_TheirInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_roster_placeholder_however_they_will_write_their(inputs)
	return en_organizer_roster_placeholder_however_they_will_write_their(inputs)
});