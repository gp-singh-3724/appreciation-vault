/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_ElsewhereInputs */

const en_crisis_elsewhere = /** @type {(inputs: Crisis_ElsewhereInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Somewhere else?`)
};

const hi_crisis_elsewhere = /** @type {(inputs: Crisis_ElsewhereInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`कहीं और हैं?`)
};

/**
* | output |
* | --- |
* | "Somewhere else?" |
*
* @param {Crisis_ElsewhereInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_elsewhere = /** @type {((inputs?: Crisis_ElsewhereInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_ElsewhereInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_elsewhere(inputs)
	return en_crisis_elsewhere(inputs)
});