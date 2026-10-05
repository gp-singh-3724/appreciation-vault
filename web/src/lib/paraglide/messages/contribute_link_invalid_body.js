/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Link_Invalid_BodyInputs */

const en_contribute_link_invalid_body = /** @type {(inputs: Contribute_Link_Invalid_BodyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`It may have been closed, or the day may have passed. Ask whoever sent it to you for a new one.`)
};

const hi_contribute_link_invalid_body = /** @type {(inputs: Contribute_Link_Invalid_BodyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`हो सकता है इसे बंद कर दिया गया हो, या वह दिन बीत चुका हो। जिसने आपको यह भेजा था, उनसे नया लिंक माँगिए।`)
};

/**
* | output |
* | --- |
* | "It may have been closed, or the day may have passed. Ask whoever sent it to you for a new one." |
*
* @param {Contribute_Link_Invalid_BodyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_link_invalid_body = /** @type {((inputs?: Contribute_Link_Invalid_BodyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Link_Invalid_BodyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_link_invalid_body(inputs)
	return en_contribute_link_invalid_body(inputs)
});