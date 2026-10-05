/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_A_Fresh_Link_And_AInputs */

const en_organizer_progress_a_fresh_link_and_a = /** @type {(inputs: Organizer_Progress_A_Fresh_Link_And_AInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`A fresh link, and a short message you can send. The old link still works.`)
};

/** @type {(inputs: Organizer_Progress_A_Fresh_Link_And_AInputs) => LocalizedString} */
const hi_organizer_progress_a_fresh_link_and_a = en_organizer_progress_a_fresh_link_and_a;

/**
* | output |
* | --- |
* | "A fresh link, and a short message you can send. The old link still works." |
*
* @param {Organizer_Progress_A_Fresh_Link_And_AInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_a_fresh_link_and_a = /** @type {((inputs?: Organizer_Progress_A_Fresh_Link_And_AInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_A_Fresh_Link_And_AInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_a_fresh_link_and_a(inputs)
	return en_organizer_progress_a_fresh_link_and_a(inputs)
});