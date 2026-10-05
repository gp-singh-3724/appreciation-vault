/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Ask_AgainInputs */

const en_organizer_progress_ask_again = /** @type {(inputs: Organizer_Progress_Ask_AgainInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Ask again`)
};

/** @type {(inputs: Organizer_Progress_Ask_AgainInputs) => LocalizedString} */
const hi_organizer_progress_ask_again = en_organizer_progress_ask_again;

/**
* | output |
* | --- |
* | "Ask again" |
*
* @param {Organizer_Progress_Ask_AgainInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_ask_again = /** @type {((inputs?: Organizer_Progress_Ask_AgainInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Ask_AgainInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_ask_again(inputs)
	return en_organizer_progress_ask_again(inputs)
});