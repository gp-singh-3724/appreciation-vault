/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Signing_In_Does_Not_TakeInputs */

const en_organizer_signin_signing_in_does_not_take = /** @type {(inputs: Organizer_Signin_Signing_In_Does_Not_TakeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Signing in does not take the link back. Anyone still holding it can still read what has already been revealed; what an account adds is a way in that does not depend on finding that message again.`)
};

/** @type {(inputs: Organizer_Signin_Signing_In_Does_Not_TakeInputs) => LocalizedString} */
const hi_organizer_signin_signing_in_does_not_take = en_organizer_signin_signing_in_does_not_take;

/**
* | output |
* | --- |
* | "Signing in does not take the link back. Anyone still holding it can still read what has already been revealed; what an account adds is a way in that does not..." |
*
* @param {Organizer_Signin_Signing_In_Does_Not_TakeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_signing_in_does_not_take = /** @type {((inputs?: Organizer_Signin_Signing_In_Does_Not_TakeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Signing_In_Does_Not_TakeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_signing_in_does_not_take(inputs)
	return en_organizer_signin_signing_in_does_not_take(inputs)
});