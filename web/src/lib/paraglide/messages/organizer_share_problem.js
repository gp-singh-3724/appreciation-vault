/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_ProblemInputs */

const en_organizer_share_problem = /** @type {(inputs: Organizer_Share_ProblemInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That did not work. Try again in a moment.`)
};

/** @type {(inputs: Organizer_Share_ProblemInputs) => LocalizedString} */
const hi_organizer_share_problem = en_organizer_share_problem;

/**
* | output |
* | --- |
* | "That did not work. Try again in a moment." |
*
* @param {Organizer_Share_ProblemInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_problem = /** @type {((inputs?: Organizer_Share_ProblemInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_ProblemInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_problem(inputs)
	return en_organizer_share_problem(inputs)
});