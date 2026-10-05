/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Undo_CtaInputs */

const en_contribute_undo_cta = /** @type {(inputs: Contribute_Undo_CtaInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Take it back`)
};

const hi_contribute_undo_cta = /** @type {(inputs: Contribute_Undo_CtaInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`इसे वापस ले लीजिए`)
};

/**
* | output |
* | --- |
* | "Take it back" |
*
* @param {Contribute_Undo_CtaInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_undo_cta = /** @type {((inputs?: Contribute_Undo_CtaInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Undo_CtaInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_undo_cta(inputs)
	return en_contribute_undo_cta(inputs)
});