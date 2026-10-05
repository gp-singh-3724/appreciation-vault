/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Link_Too_ManyInputs */

const en_link_too_many = /** @type {(inputs: Link_Too_ManyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This link has been opened a lot in the last few minutes. Wait a little and try again.`)
};

const hi_link_too_many = /** @type {(inputs: Link_Too_ManyInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह लिंक पिछले कुछ मिनटों में बहुत बार खोला गया है। थोड़ा रुककर फिर कोशिश कीजिए।`)
};

/**
* | output |
* | --- |
* | "This link has been opened a lot in the last few minutes. Wait a little and try again." |
*
* @param {Link_Too_ManyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const link_too_many = /** @type {((inputs?: Link_Too_ManyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Link_Too_ManyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_link_too_many(inputs)
	return en_link_too_many(inputs)
});