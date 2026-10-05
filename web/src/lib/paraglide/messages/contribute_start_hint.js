/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Start_HintInputs */

const en_contribute_start_hint = /** @type {(inputs: Contribute_Start_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Pick one above, and two boxes will open.`)
};

const hi_contribute_start_hint = /** @type {(inputs: Contribute_Start_HintInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`ऊपर से कोई एक चुनिए, फिर दो ख़ाने खुलेंगे।`)
};

/**
* | output |
* | --- |
* | "Pick one above, and two boxes will open." |
*
* @param {Contribute_Start_HintInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_start_hint = /** @type {((inputs?: Contribute_Start_HintInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Start_HintInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_start_hint(inputs)
	return en_contribute_start_hint(inputs)
});