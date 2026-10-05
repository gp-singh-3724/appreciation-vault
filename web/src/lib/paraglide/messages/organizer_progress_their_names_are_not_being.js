/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Their_Names_Are_Not_BeingInputs */

const en_organizer_progress_their_names_are_not_being = /** @type {(inputs: Organizer_Progress_Their_Names_Are_Not_BeingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Their names are not being shown to you here. What they wrote is, on the reading screen.`)
};

/** @type {(inputs: Organizer_Progress_Their_Names_Are_Not_BeingInputs) => LocalizedString} */
const hi_organizer_progress_their_names_are_not_being = en_organizer_progress_their_names_are_not_being;

/**
* | output |
* | --- |
* | "Their names are not being shown to you here. What they wrote is, on the reading screen." |
*
* @param {Organizer_Progress_Their_Names_Are_Not_BeingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_their_names_are_not_being = /** @type {((inputs?: Organizer_Progress_Their_Names_Are_Not_BeingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Their_Names_Are_Not_BeingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_their_names_are_not_being(inputs)
	return en_organizer_progress_their_names_are_not_being(inputs)
});