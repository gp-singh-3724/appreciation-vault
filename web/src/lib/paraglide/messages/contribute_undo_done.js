/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Undo_DoneInputs */

const en_contribute_undo_done = /** @type {(inputs: Contribute_Undo_DoneInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`It has been taken back. Nothing of it remains.`)
};

const hi_contribute_undo_done = /** @type {(inputs: Contribute_Undo_DoneInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह वापस ले ली गई है। इसका कुछ भी बाक़ी नहीं रहा।`)
};

/**
* | output |
* | --- |
* | "It has been taken back. Nothing of it remains." |
*
* @param {Contribute_Undo_DoneInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_undo_done = /** @type {((inputs?: Contribute_Undo_DoneInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Undo_DoneInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_undo_done(inputs)
	return en_contribute_undo_done(inputs)
});