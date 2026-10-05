/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Eyebrow_The_Day_ItselfInputs */

const en_organizer_schedule_eyebrow_the_day_itself = /** @type {(inputs: Organizer_Schedule_Eyebrow_The_Day_ItselfInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The day itself`)
};

/** @type {(inputs: Organizer_Schedule_Eyebrow_The_Day_ItselfInputs) => LocalizedString} */
const hi_organizer_schedule_eyebrow_the_day_itself = en_organizer_schedule_eyebrow_the_day_itself;

/**
* | output |
* | --- |
* | "The day itself" |
*
* @param {Organizer_Schedule_Eyebrow_The_Day_ItselfInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_eyebrow_the_day_itself = /** @type {((inputs?: Organizer_Schedule_Eyebrow_The_Day_ItselfInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Eyebrow_The_Day_ItselfInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_eyebrow_the_day_itself(inputs)
	return en_organizer_schedule_eyebrow_the_day_itself(inputs)
});