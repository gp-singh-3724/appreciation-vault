/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_AdvanceInputs */

const en_reveal_advance = /** @type {(inputs: Reveal_AdvanceInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Show the next message`)
};

const hi_reveal_advance = /** @type {(inputs: Reveal_AdvanceInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अगला संदेश दिखाइए`)
};

/**
* | output |
* | --- |
* | "Show the next message" |
*
* @param {Reveal_AdvanceInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_advance = /** @type {((inputs?: Reveal_AdvanceInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_AdvanceInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_advance(inputs)
	return en_reveal_advance(inputs)
});