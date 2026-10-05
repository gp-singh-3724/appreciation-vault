/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Layout_Appreciation_VaultInputs */

const en_organizer_layout_appreciation_vault = /** @type {(inputs: Organizer_Layout_Appreciation_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Appreciation Vault`)
};

/** @type {(inputs: Organizer_Layout_Appreciation_VaultInputs) => LocalizedString} */
const hi_organizer_layout_appreciation_vault = en_organizer_layout_appreciation_vault;

/**
* | output |
* | --- |
* | "Appreciation Vault" |
*
* @param {Organizer_Layout_Appreciation_VaultInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_layout_appreciation_vault = /** @type {((inputs?: Organizer_Layout_Appreciation_VaultInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Layout_Appreciation_VaultInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_layout_appreciation_vault(inputs)
	return en_organizer_layout_appreciation_vault(inputs)
});