/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Who_Has_Written_Appreciation_VaultInputs */

const en_organizer_progress_who_has_written_appreciation_vault = /** @type {(inputs: Organizer_Progress_Who_Has_Written_Appreciation_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Who has written · Appreciation Vault`)
};

/** @type {(inputs: Organizer_Progress_Who_Has_Written_Appreciation_VaultInputs) => LocalizedString} */
const hi_organizer_progress_who_has_written_appreciation_vault = en_organizer_progress_who_has_written_appreciation_vault;

/**
* | output |
* | --- |
* | "Who has written · Appreciation Vault" |
*
* @param {Organizer_Progress_Who_Has_Written_Appreciation_VaultInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_who_has_written_appreciation_vault = /** @type {((inputs?: Organizer_Progress_Who_Has_Written_Appreciation_VaultInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Who_Has_Written_Appreciation_VaultInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_who_has_written_appreciation_vault(inputs)
	return en_organizer_progress_who_has_written_appreciation_vault(inputs)
});