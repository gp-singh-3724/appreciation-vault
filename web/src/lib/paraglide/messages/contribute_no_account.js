/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_No_AccountInputs */

const en_contribute_no_account = /** @type {(inputs: Contribute_No_AccountInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`No account needed`)
};

const hi_contribute_no_account = /** @type {(inputs: Contribute_No_AccountInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`किसी खाते की ज़रूरत नहीं`)
};

/**
* | output |
* | --- |
* | "No account needed" |
*
* @param {Contribute_No_AccountInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_no_account = /** @type {((inputs?: Contribute_No_AccountInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_No_AccountInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_no_account(inputs)
	return en_contribute_no_account(inputs)
});