/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Own_Vault_CtaInputs */

const en_contribute_own_vault_cta = /** @type {(inputs: Contribute_Own_Vault_CtaInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Start a vault of your own`)
};

const hi_contribute_own_vault_cta = /** @type {(inputs: Contribute_Own_Vault_CtaInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अपना वॉल्ट शुरू कीजिए`)
};

/**
* | output |
* | --- |
* | "Start a vault of your own" |
*
* @param {Contribute_Own_Vault_CtaInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_own_vault_cta = /** @type {((inputs?: Contribute_Own_Vault_CtaInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Own_Vault_CtaInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_own_vault_cta(inputs)
	return en_contribute_own_vault_cta(inputs)
});