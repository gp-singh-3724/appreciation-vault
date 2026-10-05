/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_And_You_Never_Have_ToInputs */

const en_organizer_signin_and_you_never_have_to = /** @type {(inputs: Organizer_Signin_And_You_Never_Have_ToInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`And you never have to do this at all. The link keeps working either way — this is a second way back to the same messages, not the way to them.`)
};

/** @type {(inputs: Organizer_Signin_And_You_Never_Have_ToInputs) => LocalizedString} */
const hi_organizer_signin_and_you_never_have_to = en_organizer_signin_and_you_never_have_to;

/**
* | output |
* | --- |
* | "And you never have to do this at all. The link keeps working either way — this is a second way back to the same messages, not the way to them." |
*
* @param {Organizer_Signin_And_You_Never_Have_ToInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_and_you_never_have_to = /** @type {((inputs?: Organizer_Signin_And_You_Never_Have_ToInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_And_You_Never_Have_ToInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_and_you_never_have_to(inputs)
	return en_organizer_signin_and_you_never_have_to(inputs)
});