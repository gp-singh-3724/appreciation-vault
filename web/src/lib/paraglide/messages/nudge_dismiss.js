/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Nudge_DismissInputs */

const en_nudge_dismiss = /** @type {(inputs: Nudge_DismissInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Leave it as it is`)
};

const hi_nudge_dismiss = /** @type {(inputs: Nudge_DismissInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`जैसा है वैसा ही रहने दीजिए`)
};

/**
* | output |
* | --- |
* | "Leave it as it is" |
*
* @param {Nudge_DismissInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const nudge_dismiss = /** @type {((inputs?: Nudge_DismissInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Nudge_DismissInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_nudge_dismiss(inputs)
	return en_nudge_dismiss(inputs)
});