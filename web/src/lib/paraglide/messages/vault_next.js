/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Vault_NextInputs */

const en_vault_next = /** @type {(inputs: Vault_NextInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Next message`)
};

const hi_vault_next = /** @type {(inputs: Vault_NextInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अगला संदेश`)
};

/**
* | output |
* | --- |
* | "Next message" |
*
* @param {Vault_NextInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const vault_next = /** @type {((inputs?: Vault_NextInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Vault_NextInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_vault_next(inputs)
	return en_vault_next(inputs)
});