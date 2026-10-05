/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_Page_TitleInputs */

const en_organizer_share_page_title = /** @type {(inputs: Organizer_Share_Page_TitleInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The link · Appreciation Vault`)
};

/** @type {(inputs: Organizer_Share_Page_TitleInputs) => LocalizedString} */
const hi_organizer_share_page_title = en_organizer_share_page_title;

/**
* | output |
* | --- |
* | "The link · Appreciation Vault" |
*
* @param {Organizer_Share_Page_TitleInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_page_title = /** @type {((inputs?: Organizer_Share_Page_TitleInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_Page_TitleInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_page_title(inputs)
	return en_organizer_share_page_title(inputs)
});