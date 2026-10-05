/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Lede_Everything_The_People_You_AskInputs */

const en_organizer_new_lede_everything_the_people_you_ask = /** @type {(inputs: Organizer_New_Lede_Everything_The_People_You_AskInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Everything the people you ask will see comes from this. Their name is used in every prompt, so put it the way you would say it out loud.`)
};

/** @type {(inputs: Organizer_New_Lede_Everything_The_People_You_AskInputs) => LocalizedString} */
const hi_organizer_new_lede_everything_the_people_you_ask = en_organizer_new_lede_everything_the_people_you_ask;

/**
* | output |
* | --- |
* | "Everything the people you ask will see comes from this. Their name is used in every prompt, so put it the way you would say it out loud." |
*
* @param {Organizer_New_Lede_Everything_The_People_You_AskInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_lede_everything_the_people_you_ask = /** @type {((inputs?: Organizer_New_Lede_Everything_The_People_You_AskInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Lede_Everything_The_People_You_AskInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_lede_everything_the_people_you_ask(inputs)
	return en_organizer_new_lede_everything_the_people_you_ask(inputs)
});