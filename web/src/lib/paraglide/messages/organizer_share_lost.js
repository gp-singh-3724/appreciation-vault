/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_LostInputs */

const en_organizer_share_lost = /** @type {(inputs: Organizer_Share_LostInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`If you have lost it, make another. The old one keeps working until you stop it.`)
};

/** @type {(inputs: Organizer_Share_LostInputs) => LocalizedString} */
const hi_organizer_share_lost = en_organizer_share_lost;

/**
* | output |
* | --- |
* | "If you have lost it, make another. The old one keeps working until you stop it." |
*
* @param {Organizer_Share_LostInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_lost = /** @type {((inputs?: Organizer_Share_LostInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_LostInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_lost(inputs)
	return en_organizer_share_lost(inputs)
});