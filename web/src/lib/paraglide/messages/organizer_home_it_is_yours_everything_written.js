/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Home_It_Is_Yours_Everything_WrittenInputs */

const en_organizer_home_it_is_yours_everything_written = /** @type {(inputs: Organizer_Home_It_Is_Yours_Everything_WrittenInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`It is yours. Everything written for you is on this account now — sign in to the app with the same address and it will be there.`)
};

/** @type {(inputs: Organizer_Home_It_Is_Yours_Everything_WrittenInputs) => LocalizedString} */
const hi_organizer_home_it_is_yours_everything_written = en_organizer_home_it_is_yours_everything_written;

/**
* | output |
* | --- |
* | "It is yours. Everything written for you is on this account now — sign in to the app with the same address and it will be there." |
*
* @param {Organizer_Home_It_Is_Yours_Everything_WrittenInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_home_it_is_yours_everything_written = /** @type {((inputs?: Organizer_Home_It_Is_Yours_Everything_WrittenInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Home_It_Is_Yours_Everything_WrittenInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_home_it_is_yours_everything_written(inputs)
	return en_organizer_home_it_is_yours_everything_written(inputs)
});