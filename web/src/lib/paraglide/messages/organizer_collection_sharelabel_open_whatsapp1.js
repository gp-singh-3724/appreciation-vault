/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Sharelabel_Open_Whatsapp1Inputs */

const en_organizer_collection_sharelabel_open_whatsapp1 = /** @type {(inputs: Organizer_Collection_Sharelabel_Open_Whatsapp1Inputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Open WhatsApp`)
};

/** @type {(inputs: Organizer_Collection_Sharelabel_Open_Whatsapp1Inputs) => LocalizedString} */
const hi_organizer_collection_sharelabel_open_whatsapp1 = en_organizer_collection_sharelabel_open_whatsapp1;

/**
* | output |
* | --- |
* | "Open WhatsApp" |
*
* @param {Organizer_Collection_Sharelabel_Open_Whatsapp1Inputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
const organizer_collection_sharelabel_open_whatsapp1 = /** @type {((inputs?: Organizer_Collection_Sharelabel_Open_Whatsapp1Inputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Sharelabel_Open_Whatsapp1Inputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_sharelabel_open_whatsapp1(inputs)
	return en_organizer_collection_sharelabel_open_whatsapp1(inputs)
});
export { organizer_collection_sharelabel_open_whatsapp1 as "organizer_collection_shareLabel_open_whatsapp" }