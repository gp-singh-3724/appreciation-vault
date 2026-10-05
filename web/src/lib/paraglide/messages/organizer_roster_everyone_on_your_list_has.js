/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Roster_Everyone_On_Your_List_HasInputs */

const en_organizer_roster_everyone_on_your_list_has = /** @type {(inputs: Organizer_Roster_Everyone_On_Your_List_HasInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Everyone on your list has written.`)
};

/** @type {(inputs: Organizer_Roster_Everyone_On_Your_List_HasInputs) => LocalizedString} */
const hi_organizer_roster_everyone_on_your_list_has = en_organizer_roster_everyone_on_your_list_has;

/**
* | output |
* | --- |
* | "Everyone on your list has written." |
*
* @param {Organizer_Roster_Everyone_On_Your_List_HasInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_roster_everyone_on_your_list_has = /** @type {((inputs?: Organizer_Roster_Everyone_On_Your_List_HasInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Roster_Everyone_On_Your_List_HasInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_roster_everyone_on_your_list_has(inputs)
	return en_organizer_roster_everyone_on_your_list_has(inputs)
});