/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_Nobody_Is_Chased_By_ThisInputs */

const en_organizer_progress_nobody_is_chased_by_this = /** @type {(inputs: Organizer_Progress_Nobody_Is_Chased_By_ThisInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Nobody is chased by this product. No reminder emails, no countdowns, nothing that arrives unasked — anything that goes out, you send.`)
};

/** @type {(inputs: Organizer_Progress_Nobody_Is_Chased_By_ThisInputs) => LocalizedString} */
const hi_organizer_progress_nobody_is_chased_by_this = en_organizer_progress_nobody_is_chased_by_this;

/**
* | output |
* | --- |
* | "Nobody is chased by this product. No reminder emails, no countdowns, nothing that arrives unasked — anything that goes out, you send." |
*
* @param {Organizer_Progress_Nobody_Is_Chased_By_ThisInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_nobody_is_chased_by_this = /** @type {((inputs?: Organizer_Progress_Nobody_Is_Chased_By_ThisInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_Nobody_Is_Chased_By_ThisInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_nobody_is_chased_by_this(inputs)
	return en_organizer_progress_nobody_is_chased_by_this(inputs)
});