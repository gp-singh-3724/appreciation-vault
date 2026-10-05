/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Nothing_Has_Been_Kept_YetInputs */

const en_organizer_schedule_nothing_has_been_kept_yet = /** @type {(inputs: Organizer_Schedule_Nothing_Has_Been_Kept_YetInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Nothing has been kept yet, so there is nothing to send.`)
};

/** @type {(inputs: Organizer_Schedule_Nothing_Has_Been_Kept_YetInputs) => LocalizedString} */
const hi_organizer_schedule_nothing_has_been_kept_yet = en_organizer_schedule_nothing_has_been_kept_yet;

/**
* | output |
* | --- |
* | "Nothing has been kept yet, so there is nothing to send." |
*
* @param {Organizer_Schedule_Nothing_Has_Been_Kept_YetInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_nothing_has_been_kept_yet = /** @type {((inputs?: Organizer_Schedule_Nothing_Has_Been_Kept_YetInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Nothing_Has_Been_Kept_YetInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_nothing_has_been_kept_yet(inputs)
	return en_organizer_schedule_nothing_has_been_kept_yet(inputs)
});