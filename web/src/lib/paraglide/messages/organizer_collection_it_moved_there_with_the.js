/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_It_Moved_There_With_TheInputs */

const en_organizer_collection_it_moved_there_with_the = /** @type {(inputs: Organizer_Collection_It_Moved_There_With_TheInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`It moved there with the handover code you gave them.`)
};

/** @type {(inputs: Organizer_Collection_It_Moved_There_With_TheInputs) => LocalizedString} */
const hi_organizer_collection_it_moved_there_with_the = en_organizer_collection_it_moved_there_with_the;

/**
* | output |
* | --- |
* | "It moved there with the handover code you gave them." |
*
* @param {Organizer_Collection_It_Moved_There_With_TheInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_it_moved_there_with_the = /** @type {((inputs?: Organizer_Collection_It_Moved_There_With_TheInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_It_Moved_There_With_TheInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_it_moved_there_with_the(inputs)
	return en_organizer_collection_it_moved_there_with_the(inputs)
});