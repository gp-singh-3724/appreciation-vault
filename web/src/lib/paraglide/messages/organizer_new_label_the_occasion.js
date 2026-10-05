/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Label_The_OccasionInputs */

const en_organizer_new_label_the_occasion = /** @type {(inputs: Organizer_New_Label_The_OccasionInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The occasion`)
};

/** @type {(inputs: Organizer_New_Label_The_OccasionInputs) => LocalizedString} */
const hi_organizer_new_label_the_occasion = en_organizer_new_label_the_occasion;

/**
* | output |
* | --- |
* | "The occasion" |
*
* @param {Organizer_New_Label_The_OccasionInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_label_the_occasion = /** @type {((inputs?: Organizer_New_Label_The_OccasionInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Label_The_OccasionInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_label_the_occasion(inputs)
	return en_organizer_new_label_the_occasion(inputs)
});