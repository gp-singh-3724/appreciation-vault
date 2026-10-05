/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_In_The_AppInputs */

const en_organizer_collection_in_the_app = /** @type {(inputs: Organizer_Collection_In_The_AppInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`In the app`)
};

/** @type {(inputs: Organizer_Collection_In_The_AppInputs) => LocalizedString} */
const hi_organizer_collection_in_the_app = en_organizer_collection_in_the_app;

/**
* | output |
* | --- |
* | "In the app" |
*
* @param {Organizer_Collection_In_The_AppInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_in_the_app = /** @type {((inputs?: Organizer_Collection_In_The_AppInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_In_The_AppInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_in_the_app(inputs)
	return en_organizer_collection_in_the_app(inputs)
});