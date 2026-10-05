/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Nudge_One_TimeInputs */

const en_nudge_one_time = /** @type {(inputs: Nudge_One_TimeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`What is one time you saw that?`)
};

const hi_nudge_one_time = /** @type {(inputs: Nudge_One_TimeInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`कोई एक मौक़ा जब आपने यह देखा?`)
};

/**
* | output |
* | --- |
* | "What is one time you saw that?" |
*
* @param {Nudge_One_TimeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const nudge_one_time = /** @type {((inputs?: Nudge_One_TimeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Nudge_One_TimeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_nudge_one_time(inputs)
	return en_nudge_one_time(inputs)
});