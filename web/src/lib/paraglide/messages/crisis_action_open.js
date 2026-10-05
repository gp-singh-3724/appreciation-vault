/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Crisis_Action_OpenInputs */

const en_crisis_action_open = /** @type {(inputs: Crisis_Action_OpenInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Open`)
};

const hi_crisis_action_open = /** @type {(inputs: Crisis_Action_OpenInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`खोलें`)
};

/**
* | output |
* | --- |
* | "Open" |
*
* @param {Crisis_Action_OpenInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const crisis_action_open = /** @type {((inputs?: Crisis_Action_OpenInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Crisis_Action_OpenInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_crisis_action_open(inputs)
	return en_crisis_action_open(inputs)
});