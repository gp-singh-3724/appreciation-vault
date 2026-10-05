/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Home_Start_A_CollectionInputs */

const en_organizer_home_start_a_collection = /** @type {(inputs: Organizer_Home_Start_A_CollectionInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Start a collection`)
};

/** @type {(inputs: Organizer_Home_Start_A_CollectionInputs) => LocalizedString} */
const hi_organizer_home_start_a_collection = en_organizer_home_start_a_collection;

/**
* | output |
* | --- |
* | "Start a collection" |
*
* @param {Organizer_Home_Start_A_CollectionInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_home_start_a_collection = /** @type {((inputs?: Organizer_Home_Start_A_CollectionInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Home_Start_A_CollectionInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_home_start_a_collection(inputs)
	return en_organizer_home_start_a_collection(inputs)
});