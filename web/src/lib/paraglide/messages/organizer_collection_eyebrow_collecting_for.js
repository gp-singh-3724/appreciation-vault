/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Eyebrow_Collecting_ForInputs */

const en_organizer_collection_eyebrow_collecting_for = /** @type {(inputs: Organizer_Collection_Eyebrow_Collecting_ForInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Collecting for`)
};

/** @type {(inputs: Organizer_Collection_Eyebrow_Collecting_ForInputs) => LocalizedString} */
const hi_organizer_collection_eyebrow_collecting_for = en_organizer_collection_eyebrow_collecting_for;

/**
* | output |
* | --- |
* | "Collecting for" |
*
* @param {Organizer_Collection_Eyebrow_Collecting_ForInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_eyebrow_collecting_for = /** @type {((inputs?: Organizer_Collection_Eyebrow_Collecting_ForInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Eyebrow_Collecting_ForInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_eyebrow_collecting_for(inputs)
	return en_organizer_collection_eyebrow_collecting_for(inputs)
});