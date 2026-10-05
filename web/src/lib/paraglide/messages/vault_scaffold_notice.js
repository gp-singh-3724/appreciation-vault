/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Vault_Scaffold_NoticeInputs */

const en_vault_scaffold_notice = /** @type {(inputs: Vault_Scaffold_NoticeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Scaffold only. The read-only web vault is milestone 2.`)
};

const hi_vault_scaffold_notice = /** @type {(inputs: Vault_Scaffold_NoticeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह सिर्फ़ ढाँचा है। वेब वॉल्ट माइलस्टोन 2 में आएगा।`)
};

/**
* | output |
* | --- |
* | "Scaffold only. The read-only web vault is milestone 2." |
*
* @param {Vault_Scaffold_NoticeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const vault_scaffold_notice = /** @type {((inputs?: Vault_Scaffold_NoticeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Vault_Scaffold_NoticeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_vault_scaffold_notice(inputs)
	return en_vault_scaffold_notice(inputs)
});