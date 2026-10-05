/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_MakeInputs */

const en_organizer_share_make = /** @type {(inputs: Organizer_Share_MakeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Make the link`)
};

/** @type {(inputs: Organizer_Share_MakeInputs) => LocalizedString} */
const hi_organizer_share_make = en_organizer_share_make;

/**
* | output |
* | --- |
* | "Make the link" |
*
* @param {Organizer_Share_MakeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_make = /** @type {((inputs?: Organizer_Share_MakeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_MakeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_make(inputs)
	return en_organizer_share_make(inputs)
});