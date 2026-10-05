/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_Reading_One_Now_Still_SendsInputs */

const en_organizer_review_reading_one_now_still_sends = /** @type {(inputs: Organizer_Review_Reading_One_Now_Still_SendsInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Reading one now still sends it. It arrives on its own, the moment you keep it — late, which is not the same as never.`)
};

/** @type {(inputs: Organizer_Review_Reading_One_Now_Still_SendsInputs) => LocalizedString} */
const hi_organizer_review_reading_one_now_still_sends = en_organizer_review_reading_one_now_still_sends;

/**
* | output |
* | --- |
* | "Reading one now still sends it. It arrives on its own, the moment you keep it — late, which is not the same as never." |
*
* @param {Organizer_Review_Reading_One_Now_Still_SendsInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_reading_one_now_still_sends = /** @type {((inputs?: Organizer_Review_Reading_One_Now_Still_SendsInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_Reading_One_Now_Still_SendsInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_reading_one_now_still_sends(inputs)
	return en_organizer_review_reading_one_now_still_sends(inputs)
});