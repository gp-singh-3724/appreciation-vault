/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Vault_Reader_LabelInputs */

const en_vault_reader_label = /** @type {(inputs: Vault_Reader_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Your messages, one at a time`)
};

const hi_vault_reader_label = /** @type {(inputs: Vault_Reader_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपके संदेश, एक-एक करके`)
};

/**
* | output |
* | --- |
* | "Your messages, one at a time" |
*
* @param {Vault_Reader_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const vault_reader_label = /** @type {((inputs?: Vault_Reader_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Vault_Reader_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_vault_reader_label(inputs)
	return en_vault_reader_label(inputs)
});