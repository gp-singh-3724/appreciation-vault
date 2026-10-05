/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Example_Showed_UpInputs */

const en_example_showed_up = /** @type {(inputs: Example_Showed_UpInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`When my dad was in hospital you drove four hours and sat with me and didn’t say anything, and that was the right thing.`)
};

const hi_example_showed_up = /** @type {(inputs: Example_Showed_UpInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`जब पापा अस्पताल में थे, तब आपका चार घंटे गाड़ी चलाकर आना और मेरे पास चुपचाप बैठना — वही सही था।`)
};

/**
* | output |
* | --- |
* | "When my dad was in hospital you drove four hours and sat with me and didn’t say anything, and that was the right thing." |
*
* @param {Example_Showed_UpInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const example_showed_up = /** @type {((inputs?: Example_Showed_UpInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Example_Showed_UpInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_example_showed_up(inputs)
	return en_example_showed_up(inputs)
});