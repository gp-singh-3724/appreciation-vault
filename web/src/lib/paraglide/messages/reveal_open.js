/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_OpenInputs */

const en_reveal_open = /** @type {(inputs: Reveal_OpenInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Open`)
};

const hi_reveal_open = /** @type {(inputs: Reveal_OpenInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`खोलिए`)
};

/**
* | output |
* | --- |
* | "Open" |
*
* @param {Reveal_OpenInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_open = /** @type {((inputs?: Reveal_OpenInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_OpenInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_open(inputs)
	return en_reveal_open(inputs)
});