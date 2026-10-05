/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_None_YetInputs */

const en_organizer_share_none_yet = /** @type {(inputs: Organizer_Share_None_YetInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Nobody can write anything until there is a link.`)
};

/** @type {(inputs: Organizer_Share_None_YetInputs) => LocalizedString} */
const hi_organizer_share_none_yet = en_organizer_share_none_yet;

/**
* | output |
* | --- |
* | "Nobody can write anything until there is a link." |
*
* @param {Organizer_Share_None_YetInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_none_yet = /** @type {((inputs?: Organizer_Share_None_YetInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_None_YetInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_none_yet(inputs)
	return en_organizer_share_none_yet(inputs)
});