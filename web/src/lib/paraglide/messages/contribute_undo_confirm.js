/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Undo_ConfirmInputs */

const en_contribute_undo_confirm = /** @type {(inputs: Contribute_Undo_ConfirmInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Yes, take it back`)
};

const hi_contribute_undo_confirm = /** @type {(inputs: Contribute_Undo_ConfirmInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`हाँ, वापस ले लीजिए`)
};

/**
* | output |
* | --- |
* | "Yes, take it back" |
*
* @param {Contribute_Undo_ConfirmInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_undo_confirm = /** @type {((inputs?: Contribute_Undo_ConfirmInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Undo_ConfirmInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_undo_confirm(inputs)
	return en_contribute_undo_confirm(inputs)
});