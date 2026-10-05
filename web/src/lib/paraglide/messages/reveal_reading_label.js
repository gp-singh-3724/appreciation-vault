/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Reading_LabelInputs */

const en_reveal_reading_label = /** @type {(inputs: Reveal_Reading_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`A message`)
};

const hi_reveal_reading_label = /** @type {(inputs: Reveal_Reading_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`एक संदेश`)
};

/**
* | output |
* | --- |
* | "A message" |
*
* @param {Reveal_Reading_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_reading_label = /** @type {((inputs?: Reveal_Reading_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Reading_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_reading_label(inputs)
	return en_reveal_reading_label(inputs)
});