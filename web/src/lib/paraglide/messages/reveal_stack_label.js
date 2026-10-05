/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Stack_LabelInputs */

const en_reveal_stack_label = /** @type {(inputs: Reveal_Stack_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The messages still to read`)
};

const hi_reveal_stack_label = /** @type {(inputs: Reveal_Stack_LabelInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`अभी और संदेश बाक़ी हैं`)
};

/**
* | output |
* | --- |
* | "The messages still to read" |
*
* @param {Reveal_Stack_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_stack_label = /** @type {((inputs?: Reveal_Stack_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Stack_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_stack_label(inputs)
	return en_reveal_stack_label(inputs)
});