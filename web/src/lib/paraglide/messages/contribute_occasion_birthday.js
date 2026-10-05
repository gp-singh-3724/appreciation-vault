/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown>, date: NonNullable<unknown> }} Contribute_Occasion_BirthdayInputs */

const en_contribute_occasion_birthday = /** @type {(inputs: Contribute_Occasion_BirthdayInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name}’s birthday is on ${i?.date}`)
};

const hi_contribute_occasion_birthday = /** @type {(inputs: Contribute_Occasion_BirthdayInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name} का जन्मदिन ${i?.date} को है`)
};

/**
* | output |
* | --- |
* | "{name}’s birthday is on {date}" |
*
* @param {Contribute_Occasion_BirthdayInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_occasion_birthday = /** @type {((inputs: Contribute_Occasion_BirthdayInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Occasion_BirthdayInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_occasion_birthday(inputs)
	return en_contribute_occasion_birthday(inputs)
});