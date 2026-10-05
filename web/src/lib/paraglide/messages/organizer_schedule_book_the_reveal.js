/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Book_The_RevealInputs */

const en_organizer_schedule_book_the_reveal = /** @type {(inputs: Organizer_Schedule_Book_The_RevealInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Book the reveal`)
};

/** @type {(inputs: Organizer_Schedule_Book_The_RevealInputs) => LocalizedString} */
const hi_organizer_schedule_book_the_reveal = en_organizer_schedule_book_the_reveal;

/**
* | output |
* | --- |
* | "Book the reveal" |
*
* @param {Organizer_Schedule_Book_The_RevealInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_book_the_reveal = /** @type {((inputs?: Organizer_Schedule_Book_The_RevealInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Book_The_RevealInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_book_the_reveal(inputs)
	return en_organizer_schedule_book_the_reveal(inputs)
});