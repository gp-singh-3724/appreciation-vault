/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Own_Vault_OfferInputs */

const en_contribute_own_vault_offer = /** @type {(inputs: Contribute_Own_Vault_OfferInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Someone could be collecting these for you too.`)
};

const hi_contribute_own_vault_offer = /** @type {(inputs: Contribute_Own_Vault_OfferInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`हो सकता है कोई आपके लिए भी ऐसी बातें जमा कर रहा हो।`)
};

/**
* | output |
* | --- |
* | "Someone could be collecting these for you too." |
*
* @param {Contribute_Own_Vault_OfferInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_own_vault_offer = /** @type {((inputs?: Contribute_Own_Vault_OfferInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Own_Vault_OfferInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_own_vault_offer(inputs)
	return en_contribute_own_vault_offer(inputs)
});