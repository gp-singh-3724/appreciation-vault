/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_That_Day_And_Time_HaveInputs */

const en_organizer_schedule_that_day_and_time_have = /** @type {(inputs: Organizer_Schedule_That_Day_And_Time_HaveInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That day and time have already gone by. Choose a later one above and try again.`)
};

/** @type {(inputs: Organizer_Schedule_That_Day_And_Time_HaveInputs) => LocalizedString} */
const hi_organizer_schedule_that_day_and_time_have = en_organizer_schedule_that_day_and_time_have;

/**
* | output |
* | --- |
* | "That day and time have already gone by. Choose a later one above and try again." |
*
* @param {Organizer_Schedule_That_Day_And_Time_HaveInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_that_day_and_time_have = /** @type {((inputs?: Organizer_Schedule_That_Day_And_Time_HaveInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_That_Day_And_Time_HaveInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_that_day_and_time_have(inputs)
	return en_organizer_schedule_that_day_and_time_have(inputs)
});