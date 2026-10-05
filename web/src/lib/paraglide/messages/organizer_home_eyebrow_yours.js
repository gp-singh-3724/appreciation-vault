/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Home_Eyebrow_YoursInputs */

const en_organizer_home_eyebrow_yours = /** @type {(inputs: Organizer_Home_Eyebrow_YoursInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Yours`)
};

/** @type {(inputs: Organizer_Home_Eyebrow_YoursInputs) => LocalizedString} */
const hi_organizer_home_eyebrow_yours = en_organizer_home_eyebrow_yours;

/**
* | output |
* | --- |
* | "Yours" |
*
* @param {Organizer_Home_Eyebrow_YoursInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_home_eyebrow_yours = /** @type {((inputs?: Organizer_Home_Eyebrow_YoursInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Home_Eyebrow_YoursInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_home_eyebrow_yours(inputs)
	return en_organizer_home_eyebrow_yours(inputs)
});