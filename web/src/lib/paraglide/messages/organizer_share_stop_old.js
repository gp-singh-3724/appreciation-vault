/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_Stop_OldInputs */

const en_organizer_share_stop_old = /** @type {(inputs: Organizer_Share_Stop_OldInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Stop the old link working`)
};

/** @type {(inputs: Organizer_Share_Stop_OldInputs) => LocalizedString} */
const hi_organizer_share_stop_old = en_organizer_share_stop_old;

/**
* | output |
* | --- |
* | "Stop the old link working" |
*
* @param {Organizer_Share_Stop_OldInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_stop_old = /** @type {((inputs?: Organizer_Share_Stop_OldInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_Stop_OldInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_stop_old(inputs)
	return en_organizer_share_stop_old(inputs)
});