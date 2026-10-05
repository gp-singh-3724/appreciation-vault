/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_That_Did_Not_Go_ThroughInputs */

const en_organizer_review_that_did_not_go_through = /** @type {(inputs: Organizer_Review_That_Did_Not_Go_ThroughInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That did not go through. Try it again.`)
};

/** @type {(inputs: Organizer_Review_That_Did_Not_Go_ThroughInputs) => LocalizedString} */
const hi_organizer_review_that_did_not_go_through = en_organizer_review_that_did_not_go_through;

/**
* | output |
* | --- |
* | "That did not go through. Try it again." |
*
* @param {Organizer_Review_That_Did_Not_Go_ThroughInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_that_did_not_go_through = /** @type {((inputs?: Organizer_Review_That_Did_Not_Go_ThroughInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_That_Did_Not_Go_ThroughInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_that_did_not_go_through(inputs)
	return en_organizer_review_that_did_not_go_through(inputs)
});