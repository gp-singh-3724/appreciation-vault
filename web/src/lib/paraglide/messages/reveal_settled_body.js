/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Reveal_Settled_BodyInputs */

const en_reveal_settled_body = /** @type {(inputs: Reveal_Settled_BodyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`They will be here whenever you want them.`)
};

const hi_reveal_settled_body = /** @type {(inputs: Reveal_Settled_BodyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`जब भी मन हो, ये यहीं मिलेंगे।`)
};

/**
* | output |
* | --- |
* | "They will be here whenever you want them." |
*
* @param {Reveal_Settled_BodyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const reveal_settled_body = /** @type {((inputs?: Reveal_Settled_BodyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Reveal_Settled_BodyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_reveal_settled_body(inputs)
	return en_reveal_settled_body(inputs)
});