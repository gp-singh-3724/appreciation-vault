/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Hint_We_Send_A_Link_ThereInputs */

const en_organizer_signin_hint_we_send_a_link_there = /** @type {(inputs: Organizer_Signin_Hint_We_Send_A_Link_ThereInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`We send a link. There is no password to remember or lose.`)
};

/** @type {(inputs: Organizer_Signin_Hint_We_Send_A_Link_ThereInputs) => LocalizedString} */
const hi_organizer_signin_hint_we_send_a_link_there = en_organizer_signin_hint_we_send_a_link_there;

/**
* | output |
* | --- |
* | "We send a link. There is no password to remember or lose." |
*
* @param {Organizer_Signin_Hint_We_Send_A_Link_ThereInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_hint_we_send_a_link_there = /** @type {((inputs?: Organizer_Signin_Hint_We_Send_A_Link_ThereInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Hint_We_Send_A_Link_ThereInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_hint_we_send_a_link_there(inputs)
	return en_organizer_signin_hint_we_send_a_link_there(inputs)
});