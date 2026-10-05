/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Someone_You_Have_Not_CollectedInputs */

const en_organizer_new_someone_you_have_not_collected = /** @type {(inputs: Organizer_New_Someone_You_Have_Not_CollectedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Someone you have not collected for here before.`)
};

/** @type {(inputs: Organizer_New_Someone_You_Have_Not_CollectedInputs) => LocalizedString} */
const hi_organizer_new_someone_you_have_not_collected = en_organizer_new_someone_you_have_not_collected;

/**
* | output |
* | --- |
* | "Someone you have not collected for here before." |
*
* @param {Organizer_New_Someone_You_Have_Not_CollectedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_someone_you_have_not_collected = /** @type {((inputs?: Organizer_New_Someone_You_Have_Not_CollectedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Someone_You_Have_Not_CollectedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_someone_you_have_not_collected(inputs)
	return en_organizer_new_someone_you_have_not_collected(inputs)
});