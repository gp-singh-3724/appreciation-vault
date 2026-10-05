/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Eyebrow_How_It_Is_GoingInputs */

const en_organizer_progress_eyebrow_how_it_is_going = /** @type {(inputs: Organizer_Progress_Eyebrow_How_It_Is_GoingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`How it is going`)
};

/** @type {(inputs: Organizer_Progress_Eyebrow_How_It_Is_GoingInputs) => LocalizedString} */
const hi_organizer_progress_eyebrow_how_it_is_going = en_organizer_progress_eyebrow_how_it_is_going;

/**
* | output |
* | --- |
* | "How it is going" |
*
* @param {Organizer_Progress_Eyebrow_How_It_Is_GoingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_eyebrow_how_it_is_going = /** @type {((inputs?: Organizer_Progress_Eyebrow_How_It_Is_GoingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Eyebrow_How_It_Is_GoingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_eyebrow_how_it_is_going(inputs)
	return en_organizer_progress_eyebrow_how_it_is_going(inputs)
});