/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Continue_With_GoogleInputs */

const en_organizer_signin_continue_with_google = /** @type {(inputs: Organizer_Signin_Continue_With_GoogleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Continue with Google`)
};

/** @type {(inputs: Organizer_Signin_Continue_With_GoogleInputs) => LocalizedString} */
const hi_organizer_signin_continue_with_google = en_organizer_signin_continue_with_google;

/**
* | output |
* | --- |
* | "Continue with Google" |
*
* @param {Organizer_Signin_Continue_With_GoogleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_continue_with_google = /** @type {((inputs?: Organizer_Signin_Continue_With_GoogleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Continue_With_GoogleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_continue_with_google(inputs)
	return en_organizer_signin_continue_with_google(inputs)
});