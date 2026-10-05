/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Sound_OnInputs */

const en_reveal_sound_on = /** @type {(inputs: Reveal_Sound_OnInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`on`)
};

const hi_reveal_sound_on = /** @type {(inputs: Reveal_Sound_OnInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`चालू`)
};

/**
* | output |
* | --- |
* | "on" |
*
* @param {Reveal_Sound_OnInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_sound_on = /** @type {((inputs?: Reveal_Sound_OnInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Sound_OnInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_sound_on(inputs)
	return en_reveal_sound_on(inputs)
});