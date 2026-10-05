/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_A_Day_A_Time_AndInputs */

const en_organizer_schedule_a_day_a_time_and = /** @type {(inputs: Organizer_Schedule_A_Day_A_Time_AndInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`A day, a time and a place are all needed.`)
};

/** @type {(inputs: Organizer_Schedule_A_Day_A_Time_AndInputs) => LocalizedString} */
const hi_organizer_schedule_a_day_a_time_and = en_organizer_schedule_a_day_a_time_and;

/**
* | output |
* | --- |
* | "A day, a time and a place are all needed." |
*
* @param {Organizer_Schedule_A_Day_A_Time_AndInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_a_day_a_time_and = /** @type {((inputs?: Organizer_Schedule_A_Day_A_Time_AndInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_A_Day_A_Time_AndInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_a_day_a_time_and(inputs)
	return en_organizer_schedule_a_day_a_time_and(inputs)
});