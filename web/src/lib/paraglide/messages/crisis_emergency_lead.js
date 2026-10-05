/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_Emergency_LeadInputs */

const en_crisis_emergency_lead = /** @type {(inputs: Crisis_Emergency_LeadInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`If someone is in danger right now, call`)
};

const hi_crisis_emergency_lead = /** @type {(inputs: Crisis_Emergency_LeadInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अगर अभी किसी की जान ख़तरे में है, तो फ़ोन करें`)
};

/**
* | output |
* | --- |
* | "If someone is in danger right now, call" |
*
* @param {Crisis_Emergency_LeadInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_emergency_lead = /** @type {((inputs?: Crisis_Emergency_LeadInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_Emergency_LeadInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_emergency_lead(inputs)
	return en_crisis_emergency_lead(inputs)
});