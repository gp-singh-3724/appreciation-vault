/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Vault_PreviousInputs */

const en_vault_previous = /** @type {(inputs: Vault_PreviousInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Previous message`)
};

const hi_vault_previous = /** @type {(inputs: Vault_PreviousInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`पिछला संदेश`)
};

/**
* | output |
* | --- |
* | "Previous message" |
*
* @param {Vault_PreviousInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const vault_previous = /** @type {((inputs?: Vault_PreviousInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Vault_PreviousInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_vault_previous(inputs)
	return en_vault_previous(inputs)
});