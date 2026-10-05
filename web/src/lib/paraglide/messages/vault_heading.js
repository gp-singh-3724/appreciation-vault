/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Vault_HeadingInputs */

const en_vault_heading = /** @type {(inputs: Vault_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The vault`)
};

const hi_vault_heading = /** @type {(inputs: Vault_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`वॉल्ट`)
};

/**
* | output |
* | --- |
* | "The vault" |
*
* @param {Vault_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const vault_heading = /** @type {((inputs?: Vault_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Vault_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_vault_heading(inputs)
	return en_vault_heading(inputs)
});