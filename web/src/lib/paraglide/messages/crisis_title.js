/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_TitleInputs */

const en_crisis_title = /** @type {(inputs: Crisis_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Who to call`)
};

const hi_crisis_title = /** @type {(inputs: Crisis_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`किसे फ़ोन करें`)
};

/**
* | output |
* | --- |
* | "Who to call" |
*
* @param {Crisis_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_title = /** @type {((inputs?: Crisis_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_title(inputs)
	return en_crisis_title(inputs)
});