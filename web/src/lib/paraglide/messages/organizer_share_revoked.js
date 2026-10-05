/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_RevokedInputs */

const en_organizer_share_revoked = /** @type {(inputs: Organizer_Share_RevokedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That link no longer opens. Anything already written stays exactly where it is.`)
};

/** @type {(inputs: Organizer_Share_RevokedInputs) => LocalizedString} */
const hi_organizer_share_revoked = en_organizer_share_revoked;

/**
* | output |
* | --- |
* | "That link no longer opens. Anything already written stays exactly where it is." |
*
* @param {Organizer_Share_RevokedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_revoked = /** @type {((inputs?: Organizer_Share_RevokedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_RevokedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_revoked(inputs)
	return en_organizer_share_revoked(inputs)
});