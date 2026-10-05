/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Roster_This_List_Is_Only_OnInputs */

const en_organizer_roster_this_list_is_only_on = /** @type {(inputs: Organizer_Roster_This_List_Is_Only_OnInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This list is only on this device — it is your own note to yourself, and nobody else ever sees it.`)
};

/** @type {(inputs: Organizer_Roster_This_List_Is_Only_OnInputs) => LocalizedString} */
const hi_organizer_roster_this_list_is_only_on = en_organizer_roster_this_list_is_only_on;

/**
* | output |
* | --- |
* | "This list is only on this device — it is your own note to yourself, and nobody else ever sees it." |
*
* @param {Organizer_Roster_This_List_Is_Only_OnInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_roster_this_list_is_only_on = /** @type {((inputs?: Organizer_Roster_This_List_Is_Only_OnInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Roster_This_List_Is_Only_OnInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_roster_this_list_is_only_on(inputs)
	return en_organizer_roster_this_list_is_only_on(inputs)
});