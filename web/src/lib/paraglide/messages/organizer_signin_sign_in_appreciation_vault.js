/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Sign_In_Appreciation_VaultInputs */

const en_organizer_signin_sign_in_appreciation_vault = /** @type {(inputs: Organizer_Signin_Sign_In_Appreciation_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Sign in · Appreciation Vault`)
};

/** @type {(inputs: Organizer_Signin_Sign_In_Appreciation_VaultInputs) => LocalizedString} */
const hi_organizer_signin_sign_in_appreciation_vault = en_organizer_signin_sign_in_appreciation_vault;

/**
* | output |
* | --- |
* | "Sign in · Appreciation Vault" |
*
* @param {Organizer_Signin_Sign_In_Appreciation_VaultInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_sign_in_appreciation_vault = /** @type {((inputs?: Organizer_Signin_Sign_In_Appreciation_VaultInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Sign_In_Appreciation_VaultInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_sign_in_appreciation_vault(inputs)
	return en_organizer_signin_sign_in_appreciation_vault(inputs)
});