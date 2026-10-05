/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Example_CounterfactualInputs */

const en_example_counterfactual = /** @type {(inputs: Example_CounterfactualInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`You told me to apply for it anyway. Twice. I had already decided not to. I got it in the end, and I don’t think you know that was you.`)
};

const hi_example_counterfactual = /** @type {(inputs: Example_CounterfactualInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपने कहा था कि फिर भी अर्ज़ी दे दो। दो बार कहा। मेरा तय हो चुका था कि नहीं देनी है। आख़िर में वह मिल भी गई, और मुझे नहीं लगता कि आपको पता है कि यह आपकी वजह से हुआ।`)
};

/**
* | output |
* | --- |
* | "You told me to apply for it anyway. Twice. I had already decided not to. I got it in the end, and I don’t think you know that was you." |
*
* @param {Example_CounterfactualInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const example_counterfactual = /** @type {((inputs?: Example_CounterfactualInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Example_CounterfactualInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_example_counterfactual(inputs)
	return en_example_counterfactual(inputs)
});