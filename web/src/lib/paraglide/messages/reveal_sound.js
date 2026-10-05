/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_SoundInputs */

const en_reveal_sound = /** @type {(inputs: Reveal_SoundInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Sound`)
};

const hi_reveal_sound = /** @type {(inputs: Reveal_SoundInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आवाज़`)
};

/**
* | output |
* | --- |
* | "Sound" |
*
* @param {Reveal_SoundInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_sound = /** @type {((inputs?: Reveal_SoundInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_SoundInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_sound(inputs)
	return en_reveal_sound(inputs)
});