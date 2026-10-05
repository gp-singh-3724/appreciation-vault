/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Hint_Their_Name_Here_Already_EveryInputs */

const en_organizer_new_hint_their_name_here_already_every = /** @type {(inputs: Organizer_New_Hint_Their_Name_Here_Already_EveryInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Their name here already. Every prompt is written around it, exactly as it was last time.`)
};

/** @type {(inputs: Organizer_New_Hint_Their_Name_Here_Already_EveryInputs) => LocalizedString} */
const hi_organizer_new_hint_their_name_here_already_every = en_organizer_new_hint_their_name_here_already_every;

/**
* | output |
* | --- |
* | "Their name here already. Every prompt is written around it, exactly as it was last time." |
*
* @param {Organizer_New_Hint_Their_Name_Here_Already_EveryInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_hint_their_name_here_already_every = /** @type {((inputs?: Organizer_New_Hint_Their_Name_Here_Already_EveryInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Hint_Their_Name_Here_Already_EveryInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_hint_their_name_here_already_every(inputs)
	return en_organizer_new_hint_their_name_here_already_every(inputs)
});