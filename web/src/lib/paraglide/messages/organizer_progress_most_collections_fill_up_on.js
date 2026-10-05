/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Most_Collections_Fill_Up_OnInputs */

const en_organizer_progress_most_collections_fill_up_on = /** @type {(inputs: Organizer_Progress_Most_Collections_Fill_Up_OnInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Most collections fill up on the second ask rather than the first. A reminder makes a new link you can paste wherever the first one went.`)
};

/** @type {(inputs: Organizer_Progress_Most_Collections_Fill_Up_OnInputs) => LocalizedString} */
const hi_organizer_progress_most_collections_fill_up_on = en_organizer_progress_most_collections_fill_up_on;

/**
* | output |
* | --- |
* | "Most collections fill up on the second ask rather than the first. A reminder makes a new link you can paste wherever the first one went." |
*
* @param {Organizer_Progress_Most_Collections_Fill_Up_OnInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_most_collections_fill_up_on = /** @type {((inputs?: Organizer_Progress_Most_Collections_Fill_Up_OnInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Most_Collections_Fill_Up_OnInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_most_collections_fill_up_on(inputs)
	return en_organizer_progress_most_collections_fill_up_on(inputs)
});