/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Unavailable_BodyInputs */

const en_contribute_unavailable_body = /** @type {(inputs: Contribute_Unavailable_BodyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This is on our side, not on the link. Give it a few minutes and open it again — the link still works, and anything you had written is still here.`)
};

const hi_contribute_unavailable_body = /** @type {(inputs: Contribute_Unavailable_BodyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह गड़बड़ हमारी तरफ़ से है, लिंक में नहीं। कुछ मिनट बाद इसे फिर से खोलिए — लिंक ठीक है, और आपने जो लिखा था वह भी सुरक्षित है।`)
};

/**
* | output |
* | --- |
* | "This is on our side, not on the link. Give it a few minutes and open it again — the link still works, and anything you had written is still here." |
*
* @param {Contribute_Unavailable_BodyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_unavailable_body = /** @type {((inputs?: Contribute_Unavailable_BodyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Unavailable_BodyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_unavailable_body(inputs)
	return en_contribute_unavailable_body(inputs)
});