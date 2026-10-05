/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_The_Day_Was_Already_BookedInputs */

const en_organizer_schedule_the_day_was_already_booked = /** @type {(inputs: Organizer_Schedule_The_Day_Was_Already_BookedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The day was already booked, so nothing was changed. What is written above is what happens.`)
};

/** @type {(inputs: Organizer_Schedule_The_Day_Was_Already_BookedInputs) => LocalizedString} */
const hi_organizer_schedule_the_day_was_already_booked = en_organizer_schedule_the_day_was_already_booked;

/**
* | output |
* | --- |
* | "The day was already booked, so nothing was changed. What is written above is what happens." |
*
* @param {Organizer_Schedule_The_Day_Was_Already_BookedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_the_day_was_already_booked = /** @type {((inputs?: Organizer_Schedule_The_Day_Was_Already_BookedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_The_Day_Was_Already_BookedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_the_day_was_already_booked(inputs)
	return en_organizer_schedule_the_day_was_already_booked(inputs)
});