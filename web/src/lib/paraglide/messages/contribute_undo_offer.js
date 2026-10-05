/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Undo_OfferInputs */

const en_contribute_undo_offer = /** @type {(inputs: Contribute_Undo_OfferInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Changed your mind?`)
};

const hi_contribute_undo_offer = /** @type {(inputs: Contribute_Undo_OfferInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`मन बदल गया?`)
};

/**
* | output |
* | --- |
* | "Changed your mind?" |
*
* @param {Contribute_Undo_OfferInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_undo_offer = /** @type {((inputs?: Contribute_Undo_OfferInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Undo_OfferInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_undo_offer(inputs)
	return en_contribute_undo_offer(inputs)
});