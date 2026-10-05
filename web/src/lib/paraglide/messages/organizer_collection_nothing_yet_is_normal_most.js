/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Nothing_Yet_Is_Normal_MostInputs */

const en_organizer_collection_nothing_yet_is_normal_most = /** @type {(inputs: Organizer_Collection_Nothing_Yet_Is_Normal_MostInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Nothing yet is normal. Most collections sit still for a few days and then arrive all at once, usually after someone posts the link a second time.`)
};

/** @type {(inputs: Organizer_Collection_Nothing_Yet_Is_Normal_MostInputs) => LocalizedString} */
const hi_organizer_collection_nothing_yet_is_normal_most = en_organizer_collection_nothing_yet_is_normal_most;

/**
* | output |
* | --- |
* | "Nothing yet is normal. Most collections sit still for a few days and then arrive all at once, usually after someone posts the link a second time." |
*
* @param {Organizer_Collection_Nothing_Yet_Is_Normal_MostInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_nothing_yet_is_normal_most = /** @type {((inputs?: Organizer_Collection_Nothing_Yet_Is_Normal_MostInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Nothing_Yet_Is_Normal_MostInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_nothing_yet_is_normal_most(inputs)
	return en_organizer_collection_nothing_yet_is_normal_most(inputs)
});