/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Hint_Exactly_As_Their_Friends_SayInputs */

const en_organizer_new_hint_exactly_as_their_friends_say = /** @type {(inputs: Organizer_New_Hint_Exactly_As_Their_Friends_SayInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Exactly as their friends say it. Every prompt is written around this name rather than around “them”.`)
};

/** @type {(inputs: Organizer_New_Hint_Exactly_As_Their_Friends_SayInputs) => LocalizedString} */
const hi_organizer_new_hint_exactly_as_their_friends_say = en_organizer_new_hint_exactly_as_their_friends_say;

/**
* | output |
* | --- |
* | "Exactly as their friends say it. Every prompt is written around this name rather than around “them”." |
*
* @param {Organizer_New_Hint_Exactly_As_Their_Friends_SayInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_hint_exactly_as_their_friends_say = /** @type {((inputs?: Organizer_New_Hint_Exactly_As_Their_Friends_SayInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Hint_Exactly_As_Their_Friends_SayInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_hint_exactly_as_their_friends_say(inputs)
	return en_organizer_new_hint_exactly_as_their_friends_say(inputs)
});