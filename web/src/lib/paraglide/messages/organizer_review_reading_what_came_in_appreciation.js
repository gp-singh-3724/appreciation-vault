/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_Reading_What_Came_In_AppreciationInputs */

const en_organizer_review_reading_what_came_in_appreciation = /** @type {(inputs: Organizer_Review_Reading_What_Came_In_AppreciationInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Reading what came in · Appreciation Vault`)
};

/** @type {(inputs: Organizer_Review_Reading_What_Came_In_AppreciationInputs) => LocalizedString} */
const hi_organizer_review_reading_what_came_in_appreciation = en_organizer_review_reading_what_came_in_appreciation;

/**
* | output |
* | --- |
* | "Reading what came in · Appreciation Vault" |
*
* @param {Organizer_Review_Reading_What_Came_In_AppreciationInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_reading_what_came_in_appreciation = /** @type {((inputs?: Organizer_Review_Reading_What_Came_In_AppreciationInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_Reading_What_Came_In_AppreciationInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_reading_what_came_in_appreciation(inputs)
	return en_organizer_review_reading_what_came_in_appreciation(inputs)
});