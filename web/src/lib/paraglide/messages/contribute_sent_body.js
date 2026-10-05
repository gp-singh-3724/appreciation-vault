/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Sent_BodyInputs */

const en_contribute_sent_body = /** @type {(inputs: Contribute_Sent_BodyInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`It sits in ${i?.name}’s vault until the day, and then it is there to read.`)
};

const hi_contribute_sent_body = /** @type {(inputs: Contribute_Sent_BodyInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`यह ${i?.name} के वॉल्ट में उस दिन तक सुरक्षित रहेगी, और उस दिन पढ़ने के लिए सामने आ जाएगी।`)
};

/**
* | output |
* | --- |
* | "It sits in {name}’s vault until the day, and then it is there to read." |
*
* @param {Contribute_Sent_BodyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_sent_body = /** @type {((inputs: Contribute_Sent_BodyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Sent_BodyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_sent_body(inputs)
	return en_contribute_sent_body(inputs)
});