/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Settled_KeepInputs */

const en_reveal_settled_keep = /** @type {(inputs: Reveal_Settled_KeepInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Keep these in the app`)
};

const hi_reveal_settled_keep = /** @type {(inputs: Reveal_Settled_KeepInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`इन्हें ऐप में रखिए`)
};

/**
* | output |
* | --- |
* | "Keep these in the app" |
*
* @param {Reveal_Settled_KeepInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_settled_keep = /** @type {((inputs?: Reveal_Settled_KeepInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Settled_KeepInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_settled_keep(inputs)
	return en_reveal_settled_keep(inputs)
});