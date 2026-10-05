/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_IntroInputs */

const en_crisis_intro = /** @type {(inputs: Crisis_IntroInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`These are free, confidential, and answered by people.`)
};

const hi_crisis_intro = /** @type {(inputs: Crisis_IntroInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`ये सब मुफ़्त हैं, बात गोपनीय रहती है, और फ़ोन कोई इंसान ही उठाता है।`)
};

/**
* | output |
* | --- |
* | "These are free, confidential, and answered by people." |
*
* @param {Crisis_IntroInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_intro = /** @type {((inputs?: Crisis_IntroInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_IntroInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_intro(inputs)
	return en_crisis_intro(inputs)
});