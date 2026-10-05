/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Eyebrow_A_New_CollectionInputs */

const en_organizer_new_eyebrow_a_new_collection = /** @type {(inputs: Organizer_New_Eyebrow_A_New_CollectionInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`A new collection`)
};

/** @type {(inputs: Organizer_New_Eyebrow_A_New_CollectionInputs) => LocalizedString} */
const hi_organizer_new_eyebrow_a_new_collection = en_organizer_new_eyebrow_a_new_collection;

/**
* | output |
* | --- |
* | "A new collection" |
*
* @param {Organizer_New_Eyebrow_A_New_CollectionInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_eyebrow_a_new_collection = /** @type {((inputs?: Organizer_New_Eyebrow_A_New_CollectionInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Eyebrow_A_New_CollectionInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_eyebrow_a_new_collection(inputs)
	return en_organizer_new_eyebrow_a_new_collection(inputs)
});