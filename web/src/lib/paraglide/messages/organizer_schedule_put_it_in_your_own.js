/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Put_It_In_Your_OwnInputs */

const en_organizer_schedule_put_it_in_your_own = /** @type {(inputs: Organizer_Schedule_Put_It_In_Your_OwnInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Put it in your own calendar and it will find you — it reminds you the day before and again at the moment, and it names nobody, in case they see your screen.`)
};

/** @type {(inputs: Organizer_Schedule_Put_It_In_Your_OwnInputs) => LocalizedString} */
const hi_organizer_schedule_put_it_in_your_own = en_organizer_schedule_put_it_in_your_own;

/**
* | output |
* | --- |
* | "Put it in your own calendar and it will find you — it reminds you the day before and again at the moment, and it names nobody, in case they see your screen." |
*
* @param {Organizer_Schedule_Put_It_In_Your_OwnInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_put_it_in_your_own = /** @type {((inputs?: Organizer_Schedule_Put_It_In_Your_OwnInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Put_It_In_Your_OwnInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_put_it_in_your_own(inputs)
	return en_organizer_schedule_put_it_in_your_own(inputs)
});