/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_ContinueInputs */

const en_contribute_continue = /** @type {(inputs: Contribute_ContinueInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Continue`)
};

const hi_contribute_continue = /** @type {(inputs: Contribute_ContinueInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आगे बढ़िए`)
};

/**
* | output |
* | --- |
* | "Continue" |
*
* @param {Contribute_ContinueInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_continue = /** @type {((inputs?: Contribute_ContinueInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_ContinueInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_continue(inputs)
	return en_contribute_continue(inputs)
});