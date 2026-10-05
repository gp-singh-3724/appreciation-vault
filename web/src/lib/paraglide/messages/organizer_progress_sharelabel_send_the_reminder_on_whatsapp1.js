/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Sharelabel_Send_The_Reminder_On_Whatsapp1Inputs */

const en_organizer_progress_sharelabel_send_the_reminder_on_whatsapp1 = /** @type {(inputs: Organizer_Progress_Sharelabel_Send_The_Reminder_On_Whatsapp1Inputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Send the reminder on WhatsApp`)
};

/** @type {(inputs: Organizer_Progress_Sharelabel_Send_The_Reminder_On_Whatsapp1Inputs) => LocalizedString} */
const hi_organizer_progress_sharelabel_send_the_reminder_on_whatsapp1 = en_organizer_progress_sharelabel_send_the_reminder_on_whatsapp1;

/**
* | output |
* | --- |
* | "Send the reminder on WhatsApp" |
*
* @param {Organizer_Progress_Sharelabel_Send_The_Reminder_On_Whatsapp1Inputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
const organizer_progress_sharelabel_send_the_reminder_on_whatsapp1 = /** @type {((inputs?: Organizer_Progress_Sharelabel_Send_The_Reminder_On_Whatsapp1Inputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Sharelabel_Send_The_Reminder_On_Whatsapp1Inputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_sharelabel_send_the_reminder_on_whatsapp1(inputs)
	return en_organizer_progress_sharelabel_send_the_reminder_on_whatsapp1(inputs)
});
export { organizer_progress_sharelabel_send_the_reminder_on_whatsapp1 as "organizer_progress_shareLabel_send_the_reminder_on_whatsapp" }