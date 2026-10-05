/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Example_SaidInputs */

const en_example_said = /** @type {(inputs: Example_SaidInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`You said “you don’t have to decide tonight.” I say that to other people now. I tell them where I got it.`)
};

const hi_example_said = /** @type {(inputs: Example_SaidInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपने कहा था, ‘आज ही तय करना ज़रूरी नहीं है।’ अब यह बात दूसरों से भी कही जाती है। यह आपसे मिली थी।`)
};

/**
* | output |
* | --- |
* | "You said “you don’t have to decide tonight.” I say that to other people now. I tell them where I got it." |
*
* @param {Example_SaidInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const example_said = /** @type {((inputs?: Example_SaidInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Example_SaidInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_example_said(inputs)
	return en_example_said(inputs)
});