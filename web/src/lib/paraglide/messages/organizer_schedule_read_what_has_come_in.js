/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Read_What_Has_Come_InInputs */

const en_organizer_schedule_read_what_has_come_in = /** @type {(inputs: Organizer_Schedule_Read_What_Has_Come_InInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Read what has come in first — you book the day once you know there is something worth booking it for.`)
};

/** @type {(inputs: Organizer_Schedule_Read_What_Has_Come_InInputs) => LocalizedString} */
const hi_organizer_schedule_read_what_has_come_in = en_organizer_schedule_read_what_has_come_in;

/**
* | output |
* | --- |
* | "Read what has come in first — you book the day once you know there is something worth booking it for." |
*
* @param {Organizer_Schedule_Read_What_Has_Come_InInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_read_what_has_come_in = /** @type {((inputs?: Organizer_Schedule_Read_What_Has_Come_InInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Read_What_Has_Come_InInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_read_what_has_come_in(inputs)
	return en_organizer_schedule_read_what_has_come_in(inputs)
});