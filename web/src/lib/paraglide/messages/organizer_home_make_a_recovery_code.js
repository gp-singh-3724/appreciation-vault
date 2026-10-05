/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Home_Make_A_Recovery_CodeInputs */

const en_organizer_home_make_a_recovery_code = /** @type {(inputs: Organizer_Home_Make_A_Recovery_CodeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Make a recovery code`)
};

/** @type {(inputs: Organizer_Home_Make_A_Recovery_CodeInputs) => LocalizedString} */
const hi_organizer_home_make_a_recovery_code = en_organizer_home_make_a_recovery_code;

/**
* | output |
* | --- |
* | "Make a recovery code" |
*
* @param {Organizer_Home_Make_A_Recovery_CodeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_home_make_a_recovery_code = /** @type {((inputs?: Organizer_Home_Make_A_Recovery_CodeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Home_Make_A_Recovery_CodeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_home_make_a_recovery_code(inputs)
	return en_organizer_home_make_a_recovery_code(inputs)
});