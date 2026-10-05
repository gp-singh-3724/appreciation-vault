/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Card_UndecideInputs */

const en_organizer_card_undecide = /** @type {(inputs: Organizer_Card_UndecideInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Undecide`)
};

/** @type {(inputs: Organizer_Card_UndecideInputs) => LocalizedString} */
const hi_organizer_card_undecide = en_organizer_card_undecide;

/**
* | output |
* | --- |
* | "Undecide" |
*
* @param {Organizer_Card_UndecideInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_card_undecide = /** @type {((inputs?: Organizer_Card_UndecideInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Card_UndecideInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_card_undecide(inputs)
	return en_organizer_card_undecide(inputs)
});