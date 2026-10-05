/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Settled_TitleInputs */

const en_reveal_settled_title = /** @type {(inputs: Reveal_Settled_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`These are yours now.`)
};

const hi_reveal_settled_title = /** @type {(inputs: Reveal_Settled_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`ये अब आपके हैं।`)
};

/**
* | output |
* | --- |
* | "These are yours now." |
*
* @param {Reveal_Settled_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_settled_title = /** @type {((inputs?: Reveal_Settled_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Settled_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_settled_title(inputs)
	return en_reveal_settled_title(inputs)
});