/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Copy_It_Or_Send_ItInputs */

const en_organizer_collection_copy_it_or_send_it = /** @type {(inputs: Organizer_Collection_Copy_It_Or_Send_ItInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Copy it, or send it straight to a WhatsApp group.`)
};

/** @type {(inputs: Organizer_Collection_Copy_It_Or_Send_ItInputs) => LocalizedString} */
const hi_organizer_collection_copy_it_or_send_it = en_organizer_collection_copy_it_or_send_it;

/**
* | output |
* | --- |
* | "Copy it, or send it straight to a WhatsApp group." |
*
* @param {Organizer_Collection_Copy_It_Or_Send_ItInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_copy_it_or_send_it = /** @type {((inputs?: Organizer_Collection_Copy_It_Or_Send_ItInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Copy_It_Or_Send_ItInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_copy_it_or_send_it(inputs)
	return en_organizer_collection_copy_it_or_send_it(inputs)
});