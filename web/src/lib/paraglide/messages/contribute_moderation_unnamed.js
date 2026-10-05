/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_Moderation_UnnamedInputs */

const en_contribute_moderation_unnamed = /** @type {(inputs: Contribute_Moderation_UnnamedInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Every message is read before the day, so nothing unkind reaches ${i?.name}.`)
};

const hi_contribute_moderation_unnamed = /** @type {(inputs: Contribute_Moderation_UnnamedInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`हर बात पहले पढ़ी जाती है, ताकि कोई कड़वी बात ${i?.name} तक न पहुँचे।`)
};

/**
* | output |
* | --- |
* | "Every message is read before the day, so nothing unkind reaches {name}." |
*
* @param {Contribute_Moderation_UnnamedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_moderation_unnamed = /** @type {((inputs: Contribute_Moderation_UnnamedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Moderation_UnnamedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_moderation_unnamed(inputs)
	return en_contribute_moderation_unnamed(inputs)
});