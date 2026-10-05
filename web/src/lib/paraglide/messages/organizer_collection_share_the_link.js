/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_Share_The_LinkInputs */

const en_organizer_collection_share_the_link = /** @type {(inputs: Organizer_Collection_Share_The_LinkInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Share the link`)
};

/** @type {(inputs: Organizer_Collection_Share_The_LinkInputs) => LocalizedString} */
const hi_organizer_collection_share_the_link = en_organizer_collection_share_the_link;

/**
* | output |
* | --- |
* | "Share the link" |
*
* @param {Organizer_Collection_Share_The_LinkInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_share_the_link = /** @type {((inputs?: Organizer_Collection_Share_The_LinkInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_Share_The_LinkInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_share_the_link(inputs)
	return en_organizer_collection_share_the_link(inputs)
});