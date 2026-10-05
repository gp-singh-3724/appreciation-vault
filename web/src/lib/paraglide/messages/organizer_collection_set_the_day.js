/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Set_The_DayInputs */

const en_organizer_collection_set_the_day = /** @type {(inputs: Organizer_Collection_Set_The_DayInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Set the day`)
};

/** @type {(inputs: Organizer_Collection_Set_The_DayInputs) => LocalizedString} */
const hi_organizer_collection_set_the_day = en_organizer_collection_set_the_day;

/**
* | output |
* | --- |
* | "Set the day" |
*
* @param {Organizer_Collection_Set_The_DayInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_set_the_day = /** @type {((inputs?: Organizer_Collection_Set_The_DayInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Set_The_DayInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_set_the_day(inputs)
	return en_organizer_collection_set_the_day(inputs)
});