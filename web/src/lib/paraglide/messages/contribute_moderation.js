/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ organizer: NonNullable<unknown>, name: NonNullable<unknown> }} Contribute_ModerationInputs */

const en_contribute_moderation = /** @type {(inputs: Contribute_ModerationInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.organizer} reads each message before the day, so nothing unkind reaches ${i?.name}.`)
};

const hi_contribute_moderation = /** @type {(inputs: Contribute_ModerationInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`हर बात ${i?.organizer} के पढ़ने के बाद ही ${i?.name} तक पहुँचती है, ताकि कोई कड़वी बात वहाँ तक न पहुँचे।`)
};

/**
* | output |
* | --- |
* | "{organizer} reads each message before the day, so nothing unkind reaches {name}." |
*
* @param {Contribute_ModerationInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_moderation = /** @type {((inputs: Contribute_ModerationInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_ModerationInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_moderation(inputs)
	return en_contribute_moderation(inputs)
});