/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Who_Is_This_One_ForInputs */

const en_organizer_new_who_is_this_one_for = /** @type {(inputs: Organizer_New_Who_Is_This_One_ForInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Who is this one for?`)
};

/** @type {(inputs: Organizer_New_Who_Is_This_One_ForInputs) => LocalizedString} */
const hi_organizer_new_who_is_this_one_for = en_organizer_new_who_is_this_one_for;

/**
* | output |
* | --- |
* | "Who is this one for?" |
*
* @param {Organizer_New_Who_Is_This_One_ForInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_who_is_this_one_for = /** @type {((inputs?: Organizer_New_Who_Is_This_One_ForInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Who_Is_This_One_ForInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_who_is_this_one_for(inputs)
	return en_organizer_new_who_is_this_one_for(inputs)
});