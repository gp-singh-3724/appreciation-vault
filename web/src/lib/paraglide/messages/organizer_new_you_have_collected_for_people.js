/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_You_Have_Collected_For_PeopleInputs */

const en_organizer_new_you_have_collected_for_people = /** @type {(inputs: Organizer_New_You_Have_Collected_For_PeopleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`You have collected for people here before. Choosing one of them means everything written this time joins what they already have, rather than starting again somewhere separate.`)
};

/** @type {(inputs: Organizer_New_You_Have_Collected_For_PeopleInputs) => LocalizedString} */
const hi_organizer_new_you_have_collected_for_people = en_organizer_new_you_have_collected_for_people;

/**
* | output |
* | --- |
* | "You have collected for people here before. Choosing one of them means everything written this time joins what they already have, rather than starting again s..." |
*
* @param {Organizer_New_You_Have_Collected_For_PeopleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_you_have_collected_for_people = /** @type {((inputs?: Organizer_New_You_Have_Collected_For_PeopleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_You_Have_Collected_For_PeopleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_you_have_collected_for_people(inputs)
	return en_organizer_new_you_have_collected_for_people(inputs)
});