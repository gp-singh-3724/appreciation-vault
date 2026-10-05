/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Settled_VaultInputs */

const en_reveal_settled_vault = /** @type {(inputs: Reveal_Settled_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Open your vault`)
};

const hi_reveal_settled_vault = /** @type {(inputs: Reveal_Settled_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अपना वॉल्ट खोलिए`)
};

/**
* | output |
* | --- |
* | "Open your vault" |
*
* @param {Reveal_Settled_VaultInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_settled_vault = /** @type {((inputs?: Reveal_Settled_VaultInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Settled_VaultInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_settled_vault(inputs)
	return en_reveal_settled_vault(inputs)
});