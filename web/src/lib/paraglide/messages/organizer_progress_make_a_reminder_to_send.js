/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Make_A_Reminder_To_SendInputs */

const en_organizer_progress_make_a_reminder_to_send = /** @type {(inputs: Organizer_Progress_Make_A_Reminder_To_SendInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Make a reminder to send`)
};

/** @type {(inputs: Organizer_Progress_Make_A_Reminder_To_SendInputs) => LocalizedString} */
const hi_organizer_progress_make_a_reminder_to_send = en_organizer_progress_make_a_reminder_to_send;

/**
* | output |
* | --- |
* | "Make a reminder to send" |
*
* @param {Organizer_Progress_Make_A_Reminder_To_SendInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_make_a_reminder_to_send = /** @type {((inputs?: Organizer_Progress_Make_A_Reminder_To_SendInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Make_A_Reminder_To_SendInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_make_a_reminder_to_send(inputs)
	return en_organizer_progress_make_a_reminder_to_send(inputs)
});