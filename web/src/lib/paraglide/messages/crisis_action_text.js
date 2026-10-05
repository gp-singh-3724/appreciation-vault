/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_Action_TextInputs */

const en_crisis_action_text = /** @type {(inputs: Crisis_Action_TextInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Text`)
};

const hi_crisis_action_text = /** @type {(inputs: Crisis_Action_TextInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`संदेश भेजें`)
};

/**
* | output |
* | --- |
* | "Text" |
*
* @param {Crisis_Action_TextInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_action_text = /** @type {((inputs?: Crisis_Action_TextInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_Action_TextInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_action_text(inputs)
	return en_crisis_action_text(inputs)
});