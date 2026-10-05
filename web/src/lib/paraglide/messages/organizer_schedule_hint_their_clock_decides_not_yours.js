/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Schedule_Hint_Their_Clock_Decides_Not_YoursInputs */

const en_organizer_schedule_hint_their_clock_decides_not_yours = /** @type {(inputs: Organizer_Schedule_Hint_Their_Clock_Decides_Not_YoursInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Their clock decides, not yours. This is what makes the day right when either of you travels.`)
};

/** @type {(inputs: Organizer_Schedule_Hint_Their_Clock_Decides_Not_YoursInputs) => LocalizedString} */
const hi_organizer_schedule_hint_their_clock_decides_not_yours = en_organizer_schedule_hint_their_clock_decides_not_yours;

/**
* | output |
* | --- |
* | "Their clock decides, not yours. This is what makes the day right when either of you travels." |
*
* @param {Organizer_Schedule_Hint_Their_Clock_Decides_Not_YoursInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_schedule_hint_their_clock_decides_not_yours = /** @type {((inputs?: Organizer_Schedule_Hint_Their_Clock_Decides_Not_YoursInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Schedule_Hint_Their_Clock_Decides_Not_YoursInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_schedule_hint_their_clock_decides_not_yours(inputs)
	return en_organizer_schedule_hint_their_clock_decides_not_yours(inputs)
});