/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ organizer: NonNullable<unknown>, name: NonNullable<unknown> }} Contribute_FramingInputs */

const en_contribute_framing = /** @type {(inputs: Contribute_FramingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.organizer} is putting this together for ${i?.name}.`)
};

const hi_contribute_framing = /** @type {(inputs: Contribute_FramingInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`यह सब ${i?.organizer} की ओर से ${i?.name} के लिए इकट्ठा किया जा रहा है।`)
};

/**
* | output |
* | --- |
* | "{organizer} is putting this together for {name}." |
*
* @param {Contribute_FramingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_framing = /** @type {((inputs: Contribute_FramingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_FramingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_framing(inputs)
	return en_contribute_framing(inputs)
});