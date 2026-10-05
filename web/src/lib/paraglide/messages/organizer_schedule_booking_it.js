/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Booking_ItInputs */

const en_organizer_schedule_booking_it = /** @type {(inputs: Organizer_Schedule_Booking_ItInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Booking it`)
};

/** @type {(inputs: Organizer_Schedule_Booking_ItInputs) => LocalizedString} */
const hi_organizer_schedule_booking_it = en_organizer_schedule_booking_it;

/**
* | output |
* | --- |
* | "Booking it" |
*
* @param {Organizer_Schedule_Booking_ItInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_booking_it = /** @type {((inputs?: Organizer_Schedule_Booking_ItInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Booking_ItInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_booking_it(inputs)
	return en_organizer_schedule_booking_it(inputs)
});