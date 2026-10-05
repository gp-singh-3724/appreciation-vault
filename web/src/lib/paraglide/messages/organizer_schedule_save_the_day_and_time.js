/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Save_The_Day_And_TimeInputs */

const en_organizer_schedule_save_the_day_and_time = /** @type {(inputs: Organizer_Schedule_Save_The_Day_And_TimeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Save the day and time`)
};

/** @type {(inputs: Organizer_Schedule_Save_The_Day_And_TimeInputs) => LocalizedString} */
const hi_organizer_schedule_save_the_day_and_time = en_organizer_schedule_save_the_day_and_time;

/**
* | output |
* | --- |
* | "Save the day and time" |
*
* @param {Organizer_Schedule_Save_The_Day_And_TimeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_save_the_day_and_time = /** @type {((inputs?: Organizer_Schedule_Save_The_Day_And_TimeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Save_The_Day_And_TimeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_save_the_day_and_time(inputs)
	return en_organizer_schedule_save_the_day_and_time(inputs)
});