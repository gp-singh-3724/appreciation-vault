/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Undo_HeadingInputs */

const en_contribute_undo_heading = /** @type {(inputs: Contribute_Undo_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Take back what you wrote`)
};

const hi_contribute_undo_heading = /** @type {(inputs: Contribute_Undo_HeadingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपने जो लिखा था, उसे वापस लीजिए`)
};

/**
* | output |
* | --- |
* | "Take back what you wrote" |
*
* @param {Contribute_Undo_HeadingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_undo_heading = /** @type {((inputs?: Contribute_Undo_HeadingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Undo_HeadingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_undo_heading(inputs)
	return en_contribute_undo_heading(inputs)
});