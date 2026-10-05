/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Contribute_CoachInputs */

const en_contribute_coach = /** @type {(inputs: Contribute_CoachInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Say what actually happened. That is the part ${i?.name} will be able to believe on a bad day.`)
};

const hi_contribute_coach = /** @type {(inputs: Contribute_CoachInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`जो सचमुच हुआ, वही लिखिए। बुरे दिन में ${i?.name} को वही सहारा देगा।`)
};

/**
* | output |
* | --- |
* | "Say what actually happened. That is the part {name} will be able to believe on a bad day." |
*
* @param {Contribute_CoachInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_coach = /** @type {((inputs: Contribute_CoachInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_CoachInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_coach(inputs)
	return en_contribute_coach(inputs)
});