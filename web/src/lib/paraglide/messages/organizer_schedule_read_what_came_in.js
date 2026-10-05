/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Read_What_Came_InInputs */

const en_organizer_schedule_read_what_came_in = /** @type {(inputs: Organizer_Schedule_Read_What_Came_InInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Read what came in`)
};

/** @type {(inputs: Organizer_Schedule_Read_What_Came_InInputs) => LocalizedString} */
const hi_organizer_schedule_read_what_came_in = en_organizer_schedule_read_what_came_in;

/**
* | output |
* | --- |
* | "Read what came in" |
*
* @param {Organizer_Schedule_Read_What_Came_InInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_read_what_came_in = /** @type {((inputs?: Organizer_Schedule_Read_What_Came_InInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Read_What_Came_InInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_read_what_came_in(inputs)
	return en_organizer_schedule_read_what_came_in(inputs)
});