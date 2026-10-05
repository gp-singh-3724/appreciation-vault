/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_That_Did_Not_Work_TryInputs */

const en_organizer_progress_that_did_not_work_try = /** @type {(inputs: Organizer_Progress_That_Did_Not_Work_TryInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That did not work. Try again in a moment.`)
};

/** @type {(inputs: Organizer_Progress_That_Did_Not_Work_TryInputs) => LocalizedString} */
const hi_organizer_progress_that_did_not_work_try = en_organizer_progress_that_did_not_work_try;

/**
* | output |
* | --- |
* | "That did not work. Try again in a moment." |
*
* @param {Organizer_Progress_That_Did_Not_Work_TryInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_that_did_not_work_try = /** @type {((inputs?: Organizer_Progress_That_Did_Not_Work_TryInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_That_Did_Not_Work_TryInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_that_did_not_work_try(inputs)
	return en_organizer_progress_that_did_not_work_try(inputs)
});