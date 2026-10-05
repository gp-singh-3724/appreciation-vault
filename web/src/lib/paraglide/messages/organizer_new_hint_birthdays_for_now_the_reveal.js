/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Hint_Birthdays_For_Now_The_RevealInputs */

const en_organizer_new_hint_birthdays_for_now_the_reveal = /** @type {(inputs: Organizer_New_Hint_Birthdays_For_Now_The_RevealInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Birthdays for now. The reveal is choreographed differently for other occasions, and those come later.`)
};

/** @type {(inputs: Organizer_New_Hint_Birthdays_For_Now_The_RevealInputs) => LocalizedString} */
const hi_organizer_new_hint_birthdays_for_now_the_reveal = en_organizer_new_hint_birthdays_for_now_the_reveal;

/**
* | output |
* | --- |
* | "Birthdays for now. The reveal is choreographed differently for other occasions, and those come later." |
*
* @param {Organizer_New_Hint_Birthdays_For_Now_The_RevealInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_hint_birthdays_for_now_the_reveal = /** @type {((inputs?: Organizer_New_Hint_Birthdays_For_Now_The_RevealInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Hint_Birthdays_For_Now_The_RevealInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_hint_birthdays_for_now_the_reveal(inputs)
	return en_organizer_new_hint_birthdays_for_now_the_reveal(inputs)
});