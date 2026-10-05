/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_If_That_Address_Can_ReceiveInputs */

const en_organizer_signin_if_that_address_can_receive = /** @type {(inputs: Organizer_Signin_If_That_Address_Can_ReceiveInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`If that address can receive mail, a link is on its way. Open it on this device.`)
};

/** @type {(inputs: Organizer_Signin_If_That_Address_Can_ReceiveInputs) => LocalizedString} */
const hi_organizer_signin_if_that_address_can_receive = en_organizer_signin_if_that_address_can_receive;

/**
* | output |
* | --- |
* | "If that address can receive mail, a link is on its way. Open it on this device." |
*
* @param {Organizer_Signin_If_That_Address_Can_ReceiveInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_if_that_address_can_receive = /** @type {((inputs?: Organizer_Signin_If_That_Address_Can_ReceiveInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_If_That_Address_Can_ReceiveInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_if_that_address_can_receive(inputs)
	return en_organizer_signin_if_that_address_can_receive(inputs)
});