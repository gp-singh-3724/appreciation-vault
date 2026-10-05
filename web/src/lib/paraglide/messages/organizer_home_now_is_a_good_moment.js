/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Home_Now_Is_A_Good_MomentInputs */

const en_organizer_home_now_is_a_good_moment = /** @type {(inputs: Organizer_Home_Now_Is_A_Good_MomentInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Now is a good moment to make a recovery code, so that losing this mailbox one day is not the end of it.`)
};

/** @type {(inputs: Organizer_Home_Now_Is_A_Good_MomentInputs) => LocalizedString} */
const hi_organizer_home_now_is_a_good_moment = en_organizer_home_now_is_a_good_moment;

/**
* | output |
* | --- |
* | "Now is a good moment to make a recovery code, so that losing this mailbox one day is not the end of it." |
*
* @param {Organizer_Home_Now_Is_A_Good_MomentInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_home_now_is_a_good_moment = /** @type {((inputs?: Organizer_Home_Now_Is_A_Good_MomentInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Home_Now_Is_A_Good_MomentInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_home_now_is_a_good_moment(inputs)
	return en_organizer_home_now_is_a_good_moment(inputs)
});