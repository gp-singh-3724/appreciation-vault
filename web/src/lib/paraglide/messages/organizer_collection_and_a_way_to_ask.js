/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Collection_And_A_Way_To_AskInputs */

const en_organizer_collection_and_a_way_to_ask = /** @type {(inputs: Organizer_Collection_And_A_Way_To_AskInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`And a way to ask the ones who have not.`)
};

/** @type {(inputs: Organizer_Collection_And_A_Way_To_AskInputs) => LocalizedString} */
const hi_organizer_collection_and_a_way_to_ask = en_organizer_collection_and_a_way_to_ask;

/**
* | output |
* | --- |
* | "And a way to ask the ones who have not." |
*
* @param {Organizer_Collection_And_A_Way_To_AskInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_collection_and_a_way_to_ask = /** @type {((inputs?: Organizer_Collection_And_A_Way_To_AskInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Collection_And_A_Way_To_AskInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_collection_and_a_way_to_ask(inputs)
	return en_organizer_collection_and_a_way_to_ask(inputs)
});