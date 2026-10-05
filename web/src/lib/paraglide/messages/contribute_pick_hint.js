/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Pick_HintInputs */

const en_contribute_pick_hint = /** @type {(inputs: Contribute_Pick_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Pick one. There is no wrong choice.`)
};

const hi_contribute_pick_hint = /** @type {(inputs: Contribute_Pick_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`कोई एक चुनिए। कोई ग़लत चुनाव नहीं है।`)
};

/**
* | output |
* | --- |
* | "Pick one. There is no wrong choice." |
*
* @param {Contribute_Pick_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_pick_hint = /** @type {((inputs?: Contribute_Pick_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Pick_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_pick_hint(inputs)
	return en_contribute_pick_hint(inputs)
});