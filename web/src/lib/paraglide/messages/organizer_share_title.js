/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_TitleInputs */

const en_organizer_share_title = /** @type {(inputs: Organizer_Share_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`One link, however you already talk to people`)
};

/** @type {(inputs: Organizer_Share_TitleInputs) => LocalizedString} */
const hi_organizer_share_title = en_organizer_share_title;

/**
* | output |
* | --- |
* | "One link, however you already talk to people" |
*
* @param {Organizer_Share_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_title = /** @type {((inputs?: Organizer_Share_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_title(inputs)
	return en_organizer_share_title(inputs)
});