/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Booked_The_Unlocking_Is_OutInputs */

const en_organizer_schedule_booked_the_unlocking_is_out = /** @type {(inputs: Organizer_Schedule_Booked_The_Unlocking_Is_OutInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Booked. The unlocking is out of everyone's hands now, including yours — it happens on the day even if you never open this again.`)
};

/** @type {(inputs: Organizer_Schedule_Booked_The_Unlocking_Is_OutInputs) => LocalizedString} */
const hi_organizer_schedule_booked_the_unlocking_is_out = en_organizer_schedule_booked_the_unlocking_is_out;

/**
* | output |
* | --- |
* | "Booked. The unlocking is out of everyone's hands now, including yours — it happens on the day even if you never open this again." |
*
* @param {Organizer_Schedule_Booked_The_Unlocking_Is_OutInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_booked_the_unlocking_is_out = /** @type {((inputs?: Organizer_Schedule_Booked_The_Unlocking_Is_OutInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Booked_The_Unlocking_Is_OutInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_booked_the_unlocking_is_out(inputs)
	return en_organizer_schedule_booked_the_unlocking_is_out(inputs)
});