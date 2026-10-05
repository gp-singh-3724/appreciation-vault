/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_There_Is_Nothing_To_DoInputs */

const en_organizer_review_there_is_nothing_to_do = /** @type {(inputs: Organizer_Review_There_Is_Nothing_To_DoInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`There is nothing to do here until somebody writes. Most collections fill up after the link gets posted a second time.`)
};

/** @type {(inputs: Organizer_Review_There_Is_Nothing_To_DoInputs) => LocalizedString} */
const hi_organizer_review_there_is_nothing_to_do = en_organizer_review_there_is_nothing_to_do;

/**
* | output |
* | --- |
* | "There is nothing to do here until somebody writes. Most collections fill up after the link gets posted a second time." |
*
* @param {Organizer_Review_There_Is_Nothing_To_DoInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_there_is_nothing_to_do = /** @type {((inputs?: Organizer_Review_There_Is_Nothing_To_DoInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_There_Is_Nothing_To_DoInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_there_is_nothing_to_do(inputs)
	return en_organizer_review_there_is_nothing_to_do(inputs)
});