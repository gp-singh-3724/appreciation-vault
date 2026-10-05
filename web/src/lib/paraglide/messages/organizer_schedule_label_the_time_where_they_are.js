/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Label_The_Time_Where_They_AreInputs */

const en_organizer_schedule_label_the_time_where_they_are = /** @type {(inputs: Organizer_Schedule_Label_The_Time_Where_They_AreInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The time, where they are`)
};

/** @type {(inputs: Organizer_Schedule_Label_The_Time_Where_They_AreInputs) => LocalizedString} */
const hi_organizer_schedule_label_the_time_where_they_are = en_organizer_schedule_label_the_time_where_they_are;

/**
* | output |
* | --- |
* | "The time, where they are" |
*
* @param {Organizer_Schedule_Label_The_Time_Where_They_AreInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_label_the_time_where_they_are = /** @type {((inputs?: Organizer_Schedule_Label_The_Time_Where_They_AreInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Label_The_Time_Where_They_AreInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_label_the_time_where_they_are(inputs)
	return en_organizer_schedule_label_the_time_where_they_are(inputs)
});