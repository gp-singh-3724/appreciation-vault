/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_WhatsappInputs */

const en_organizer_share_whatsapp = /** @type {(inputs: Organizer_Share_WhatsappInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Send it on WhatsApp`)
};

/** @type {(inputs: Organizer_Share_WhatsappInputs) => LocalizedString} */
const hi_organizer_share_whatsapp = en_organizer_share_whatsapp;

/**
* | output |
* | --- |
* | "Send it on WhatsApp" |
*
* @param {Organizer_Share_WhatsappInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_whatsapp = /** @type {((inputs?: Organizer_Share_WhatsappInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_WhatsappInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_whatsapp(inputs)
	return en_organizer_share_whatsapp(inputs)
});