/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_The_Person_Who_Organised_ThisInputs */

const en_organizer_signin_the_person_who_organised_this = /** @type {(inputs: Organizer_Signin_The_Person_Who_Organised_ThisInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The person who organised this can see which address claimed the vault. That is on purpose — they are the only one who can tell whether the link reached you or reached the wrong person — and it is the one address this product ever shows to anybody.`)
};

/** @type {(inputs: Organizer_Signin_The_Person_Who_Organised_ThisInputs) => LocalizedString} */
const hi_organizer_signin_the_person_who_organised_this = en_organizer_signin_the_person_who_organised_this;

/**
* | output |
* | --- |
* | "The person who organised this can see which address claimed the vault. That is on purpose — they are the only one who can tell whether the link reached you o..." |
*
* @param {Organizer_Signin_The_Person_Who_Organised_ThisInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_the_person_who_organised_this = /** @type {((inputs?: Organizer_Signin_The_Person_Who_Organised_ThisInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_The_Person_Who_Organised_ThisInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_the_person_who_organised_this(inputs)
	return en_organizer_signin_the_person_who_organised_this(inputs)
});