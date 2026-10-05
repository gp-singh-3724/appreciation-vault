/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Set_The_Day_FirstInputs */

const en_organizer_collection_set_the_day_first = /** @type {(inputs: Organizer_Collection_Set_The_Day_FirstInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Set the day first.`)
};

/** @type {(inputs: Organizer_Collection_Set_The_Day_FirstInputs) => LocalizedString} */
const hi_organizer_collection_set_the_day_first = en_organizer_collection_set_the_day_first;

/**
* | output |
* | --- |
* | "Set the day first." |
*
* @param {Organizer_Collection_Set_The_Day_FirstInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_set_the_day_first = /** @type {((inputs?: Organizer_Collection_Set_The_Day_FirstInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Set_The_Day_FirstInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_set_the_day_first(inputs)
	return en_organizer_collection_set_the_day_first(inputs)
});