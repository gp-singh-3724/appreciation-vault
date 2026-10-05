/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Label_Your_EmailInputs */

const en_organizer_signin_label_your_email = /** @type {(inputs: Organizer_Signin_Label_Your_EmailInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Your email`)
};

/** @type {(inputs: Organizer_Signin_Label_Your_EmailInputs) => LocalizedString} */
const hi_organizer_signin_label_your_email = en_organizer_signin_label_your_email;

/**
* | output |
* | --- |
* | "Your email" |
*
* @param {Organizer_Signin_Label_Your_EmailInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_label_your_email = /** @type {((inputs?: Organizer_Signin_Label_Your_EmailInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Label_Your_EmailInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_label_your_email(inputs)
	return en_organizer_signin_label_your_email(inputs)
});