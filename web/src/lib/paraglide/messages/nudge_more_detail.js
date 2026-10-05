/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Nudge_More_DetailInputs */

const en_nudge_more_detail = /** @type {(inputs: Nudge_More_DetailInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Can you say where you were, or roughly when this was?`)
};

const hi_nudge_more_detail = /** @type {(inputs: Nudge_More_DetailInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`यह कहाँ की बात है, या लगभग कब की?`)
};

/**
* | output |
* | --- |
* | "Can you say where you were, or roughly when this was?" |
*
* @param {Nudge_More_DetailInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const nudge_more_detail = /** @type {((inputs?: Nudge_More_DetailInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Nudge_More_DetailInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_nudge_more_detail(inputs)
	return en_nudge_more_detail(inputs)
});