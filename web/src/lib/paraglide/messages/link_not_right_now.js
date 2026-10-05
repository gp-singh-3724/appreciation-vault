/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Link_Not_Right_NowInputs */

const en_link_not_right_now = /** @type {(inputs: Link_Not_Right_NowInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This cannot be opened right now. Nothing has been lost — give it a few minutes and try the link again.`)
};

const hi_link_not_right_now = /** @type {(inputs: Link_Not_Right_NowInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह अभी नहीं खुल पा रहा। कुछ भी खोया नहीं है — कुछ मिनट रुककर लिंक फिर से खोलिए।`)
};

/**
* | output |
* | --- |
* | "This cannot be opened right now. Nothing has been lost — give it a few minutes and try the link again." |
*
* @param {Link_Not_Right_NowInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const link_not_right_now = /** @type {((inputs?: Link_Not_Right_NowInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Link_Not_Right_NowInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_link_not_right_now(inputs)
	return en_link_not_right_now(inputs)
});