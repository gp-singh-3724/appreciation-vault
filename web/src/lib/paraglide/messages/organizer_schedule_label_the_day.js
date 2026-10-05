/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Label_The_DayInputs */

const en_organizer_schedule_label_the_day = /** @type {(inputs: Organizer_Schedule_Label_The_DayInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The day`)
};

/** @type {(inputs: Organizer_Schedule_Label_The_DayInputs) => LocalizedString} */
const hi_organizer_schedule_label_the_day = en_organizer_schedule_label_the_day;

/**
* | output |
* | --- |
* | "The day" |
*
* @param {Organizer_Schedule_Label_The_DayInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_label_the_day = /** @type {((inputs?: Organizer_Schedule_Label_The_DayInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Label_The_DayInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_label_the_day(inputs)
	return en_organizer_schedule_label_the_day(inputs)
});