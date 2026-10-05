/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Vault_IntroInputs */

const en_vault_intro = /** @type {(inputs: Vault_IntroInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`One at a time. They are not going anywhere.`)
};

const hi_vault_intro = /** @type {(inputs: Vault_IntroInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`एक बार में एक। ये कहीं नहीं जा रहे।`)
};

/**
* | output |
* | --- |
* | "One at a time. They are not going anywhere." |
*
* @param {Vault_IntroInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const vault_intro = /** @type {((inputs?: Vault_IntroInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Vault_IntroInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_vault_intro(inputs)
	return en_vault_intro(inputs)
});