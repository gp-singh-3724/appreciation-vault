/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_Action_CallInputs */

const en_crisis_action_call = /** @type {(inputs: Crisis_Action_CallInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Call`)
};

const hi_crisis_action_call = /** @type {(inputs: Crisis_Action_CallInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`फ़ोन करें`)
};

/**
* | output |
* | --- |
* | "Call" |
*
* @param {Crisis_Action_CallInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_action_call = /** @type {((inputs?: Crisis_Action_CallInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_Action_CallInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_action_call(inputs)
	return en_crisis_action_call(inputs)
});