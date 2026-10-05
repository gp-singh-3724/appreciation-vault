/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Sound_OffInputs */

const en_reveal_sound_off = /** @type {(inputs: Reveal_Sound_OffInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`off`)
};

const hi_reveal_sound_off = /** @type {(inputs: Reveal_Sound_OffInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`बंद`)
};

/**
* | output |
* | --- |
* | "off" |
*
* @param {Reveal_Sound_OffInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_sound_off = /** @type {((inputs?: Reveal_Sound_OffInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Sound_OffInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_sound_off(inputs)
	return en_reveal_sound_off(inputs)
});