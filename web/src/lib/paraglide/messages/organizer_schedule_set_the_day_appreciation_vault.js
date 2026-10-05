/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Set_The_Day_Appreciation_VaultInputs */

const en_organizer_schedule_set_the_day_appreciation_vault = /** @type {(inputs: Organizer_Schedule_Set_The_Day_Appreciation_VaultInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Set the day · Appreciation Vault`)
};

/** @type {(inputs: Organizer_Schedule_Set_The_Day_Appreciation_VaultInputs) => LocalizedString} */
const hi_organizer_schedule_set_the_day_appreciation_vault = en_organizer_schedule_set_the_day_appreciation_vault;

/**
* | output |
* | --- |
* | "Set the day · Appreciation Vault" |
*
* @param {Organizer_Schedule_Set_The_Day_Appreciation_VaultInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_set_the_day_appreciation_vault = /** @type {((inputs?: Organizer_Schedule_Set_The_Day_Appreciation_VaultInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Set_The_Day_Appreciation_VaultInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_set_the_day_appreciation_vault(inputs)
	return en_organizer_schedule_set_the_day_appreciation_vault(inputs)
});