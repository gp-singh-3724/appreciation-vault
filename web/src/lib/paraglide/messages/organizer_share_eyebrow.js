/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_EyebrowInputs */

const en_organizer_share_eyebrow = /** @type {(inputs: Organizer_Share_EyebrowInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Share it`)
};

/** @type {(inputs: Organizer_Share_EyebrowInputs) => LocalizedString} */
const hi_organizer_share_eyebrow = en_organizer_share_eyebrow;

/**
* | output |
* | --- |
* | "Share it" |
*
* @param {Organizer_Share_EyebrowInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_eyebrow = /** @type {((inputs?: Organizer_Share_EyebrowInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_EyebrowInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_eyebrow(inputs)
	return en_organizer_share_eyebrow(inputs)
});