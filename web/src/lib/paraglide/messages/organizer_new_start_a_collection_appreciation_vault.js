/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Start_A_Collection_Appreciation_VaultInputs */

const en_organizer_new_start_a_collection_appreciation_vault = /** @type {(inputs: Organizer_New_Start_A_Collection_Appreciation_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Start a collection · Appreciation Vault`)
};

/** @type {(inputs: Organizer_New_Start_A_Collection_Appreciation_VaultInputs) => LocalizedString} */
const hi_organizer_new_start_a_collection_appreciation_vault = en_organizer_new_start_a_collection_appreciation_vault;

/**
* | output |
* | --- |
* | "Start a collection · Appreciation Vault" |
*
* @param {Organizer_New_Start_A_Collection_Appreciation_VaultInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_start_a_collection_appreciation_vault = /** @type {((inputs?: Organizer_New_Start_A_Collection_Appreciation_VaultInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Start_A_Collection_Appreciation_VaultInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_start_a_collection_appreciation_vault(inputs)
	return en_organizer_new_start_a_collection_appreciation_vault(inputs)
});