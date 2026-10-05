/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_Close_It_To_New_MessagesInputs */

const en_organizer_review_close_it_to_new_messages = /** @type {(inputs: Organizer_Review_Close_It_To_New_MessagesInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Close it to new messages`)
};

/** @type {(inputs: Organizer_Review_Close_It_To_New_MessagesInputs) => LocalizedString} */
const hi_organizer_review_close_it_to_new_messages = en_organizer_review_close_it_to_new_messages;

/**
* | output |
* | --- |
* | "Close it to new messages" |
*
* @param {Organizer_Review_Close_It_To_New_MessagesInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_close_it_to_new_messages = /** @type {((inputs?: Organizer_Review_Close_It_To_New_MessagesInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_Close_It_To_New_MessagesInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_close_it_to_new_messages(inputs)
	return en_organizer_review_close_it_to_new_messages(inputs)
});