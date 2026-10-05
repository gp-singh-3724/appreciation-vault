/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Title_Who_Is_It_ForInputs */

const en_organizer_new_title_who_is_it_for = /** @type {(inputs: Organizer_New_Title_Who_Is_It_ForInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Who is it for?`)
};

/** @type {(inputs: Organizer_New_Title_Who_Is_It_ForInputs) => LocalizedString} */
const hi_organizer_new_title_who_is_it_for = en_organizer_new_title_who_is_it_for;

/**
* | output |
* | --- |
* | "Who is it for?" |
*
* @param {Organizer_New_Title_Who_Is_It_ForInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_title_who_is_it_for = /** @type {((inputs?: Organizer_New_Title_Who_Is_It_ForInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Title_Who_Is_It_ForInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_title_who_is_it_for(inputs)
	return en_organizer_new_title_who_is_it_for(inputs)
});