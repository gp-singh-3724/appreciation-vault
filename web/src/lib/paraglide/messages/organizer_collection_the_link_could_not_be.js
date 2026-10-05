/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_The_Link_Could_Not_BeInputs */

const en_organizer_collection_the_link_could_not_be = /** @type {(inputs: Organizer_Collection_The_Link_Could_Not_BeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The link could not be made. Try again in a moment.`)
};

/** @type {(inputs: Organizer_Collection_The_Link_Could_Not_BeInputs) => LocalizedString} */
const hi_organizer_collection_the_link_could_not_be = en_organizer_collection_the_link_could_not_be;

/**
* | output |
* | --- |
* | "The link could not be made. Try again in a moment." |
*
* @param {Organizer_Collection_The_Link_Could_Not_BeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_the_link_could_not_be = /** @type {((inputs?: Organizer_Collection_The_Link_Could_Not_BeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_The_Link_Could_Not_BeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_the_link_could_not_be(inputs)
	return en_organizer_collection_the_link_could_not_be(inputs)
});