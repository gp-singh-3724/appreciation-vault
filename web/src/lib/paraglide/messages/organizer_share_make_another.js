/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_Make_AnotherInputs */

const en_organizer_share_make_another = /** @type {(inputs: Organizer_Share_Make_AnotherInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Make another link`)
};

/** @type {(inputs: Organizer_Share_Make_AnotherInputs) => LocalizedString} */
const hi_organizer_share_make_another = en_organizer_share_make_another;

/**
* | output |
* | --- |
* | "Make another link" |
*
* @param {Organizer_Share_Make_AnotherInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_make_another = /** @type {((inputs?: Organizer_Share_Make_AnotherInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_Make_AnotherInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_make_another(inputs)
	return en_organizer_share_make_another(inputs)
});