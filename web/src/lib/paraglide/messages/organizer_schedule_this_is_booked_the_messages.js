/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_This_Is_Booked_The_MessagesInputs */

const en_organizer_schedule_this_is_booked_the_messages = /** @type {(inputs: Organizer_Schedule_This_Is_Booked_The_MessagesInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This is booked. The messages unlock on their own at that moment, whether or not anyone is awake or online.`)
};

/** @type {(inputs: Organizer_Schedule_This_Is_Booked_The_MessagesInputs) => LocalizedString} */
const hi_organizer_schedule_this_is_booked_the_messages = en_organizer_schedule_this_is_booked_the_messages;

/**
* | output |
* | --- |
* | "This is booked. The messages unlock on their own at that moment, whether or not anyone is awake or online." |
*
* @param {Organizer_Schedule_This_Is_Booked_The_MessagesInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_this_is_booked_the_messages = /** @type {((inputs?: Organizer_Schedule_This_Is_Booked_The_MessagesInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_This_Is_Booked_The_MessagesInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_this_is_booked_the_messages(inputs)
	return en_organizer_schedule_this_is_booked_the_messages(inputs)
});