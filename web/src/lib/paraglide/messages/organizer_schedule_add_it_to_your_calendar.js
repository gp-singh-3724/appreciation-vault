/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Add_It_To_Your_CalendarInputs */

const en_organizer_schedule_add_it_to_your_calendar = /** @type {(inputs: Organizer_Schedule_Add_It_To_Your_CalendarInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Add it to your calendar`)
};

/** @type {(inputs: Organizer_Schedule_Add_It_To_Your_CalendarInputs) => LocalizedString} */
const hi_organizer_schedule_add_it_to_your_calendar = en_organizer_schedule_add_it_to_your_calendar;

/**
* | output |
* | --- |
* | "Add it to your calendar" |
*
* @param {Organizer_Schedule_Add_It_To_Your_CalendarInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_add_it_to_your_calendar = /** @type {((inputs?: Organizer_Schedule_Add_It_To_Your_CalendarInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Add_It_To_Your_CalendarInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_add_it_to_your_calendar(inputs)
	return en_organizer_schedule_add_it_to_your_calendar(inputs)
});