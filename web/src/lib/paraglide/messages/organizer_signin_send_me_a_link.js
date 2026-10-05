/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Send_Me_A_LinkInputs */

const en_organizer_signin_send_me_a_link = /** @type {(inputs: Organizer_Signin_Send_Me_A_LinkInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Send me a link`)
};

/** @type {(inputs: Organizer_Signin_Send_Me_A_LinkInputs) => LocalizedString} */
const hi_organizer_signin_send_me_a_link = en_organizer_signin_send_me_a_link;

/**
* | output |
* | --- |
* | "Send me a link" |
*
* @param {Organizer_Signin_Send_Me_A_LinkInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_send_me_a_link = /** @type {((inputs?: Organizer_Signin_Send_Me_A_LinkInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Send_Me_A_LinkInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_send_me_a_link(inputs)
	return en_organizer_signin_send_me_a_link(inputs)
});