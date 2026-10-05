/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_ReassuranceInputs */

const en_crisis_reassurance = /** @type {(inputs: Crisis_ReassuranceInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`You do not have to be in crisis to call one. Most of the people who ring are having an ordinary bad night.`)
};

const hi_crisis_reassurance = /** @type {(inputs: Crisis_ReassuranceInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`फ़ोन करने के लिए हालत का बहुत बुरा होना ज़रूरी नहीं है। ज़्यादातर लोग बस एक ख़राब दिन के बाद फ़ोन करते हैं।`)
};

/**
* | output |
* | --- |
* | "You do not have to be in crisis to call one. Most of the people who ring are having an ordinary bad night." |
*
* @param {Crisis_ReassuranceInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_reassurance = /** @type {((inputs?: Crisis_ReassuranceInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_ReassuranceInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_reassurance(inputs)
	return en_crisis_reassurance(inputs)
});