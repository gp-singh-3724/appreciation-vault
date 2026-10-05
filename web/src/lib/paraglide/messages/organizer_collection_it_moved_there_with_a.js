/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_It_Moved_There_With_AInputs */

const en_organizer_collection_it_moved_there_with_a = /** @type {(inputs: Organizer_Collection_It_Moved_There_With_AInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`It moved there with a recovery code.`)
};

/** @type {(inputs: Organizer_Collection_It_Moved_There_With_AInputs) => LocalizedString} */
const hi_organizer_collection_it_moved_there_with_a = en_organizer_collection_it_moved_there_with_a;

/**
* | output |
* | --- |
* | "It moved there with a recovery code." |
*
* @param {Organizer_Collection_It_Moved_There_With_AInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_it_moved_there_with_a = /** @type {((inputs?: Organizer_Collection_It_Moved_There_With_AInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_It_Moved_There_With_AInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_it_moved_there_with_a(inputs)
	return en_organizer_collection_it_moved_there_with_a(inputs)
});