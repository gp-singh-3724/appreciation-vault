/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Title_Who_Has_WrittenInputs */

const en_organizer_progress_title_who_has_written = /** @type {(inputs: Organizer_Progress_Title_Who_Has_WrittenInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Who has written`)
};

/** @type {(inputs: Organizer_Progress_Title_Who_Has_WrittenInputs) => LocalizedString} */
const hi_organizer_progress_title_who_has_written = en_organizer_progress_title_who_has_written;

/**
* | output |
* | --- |
* | "Who has written" |
*
* @param {Organizer_Progress_Title_Who_Has_WrittenInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_title_who_has_written = /** @type {((inputs?: Organizer_Progress_Title_Who_Has_WrittenInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Title_Who_Has_WrittenInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_title_who_has_written(inputs)
	return en_organizer_progress_title_who_has_written(inputs)
});