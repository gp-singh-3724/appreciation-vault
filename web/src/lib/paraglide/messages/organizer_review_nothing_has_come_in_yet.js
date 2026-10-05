/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_Nothing_Has_Come_In_YetInputs */

const en_organizer_review_nothing_has_come_in_yet = /** @type {(inputs: Organizer_Review_Nothing_Has_Come_In_YetInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Nothing has come in yet.`)
};

/** @type {(inputs: Organizer_Review_Nothing_Has_Come_In_YetInputs) => LocalizedString} */
const hi_organizer_review_nothing_has_come_in_yet = en_organizer_review_nothing_has_come_in_yet;

/**
* | output |
* | --- |
* | "Nothing has come in yet." |
*
* @param {Organizer_Review_Nothing_Has_Come_In_YetInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_nothing_has_come_in_yet = /** @type {((inputs?: Organizer_Review_Nothing_Has_Come_In_YetInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_Nothing_Has_Come_In_YetInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_nothing_has_come_in_yet(inputs)
	return en_organizer_review_nothing_has_come_in_yet(inputs)
});