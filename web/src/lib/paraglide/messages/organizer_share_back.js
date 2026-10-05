/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Organizer_Share_BackInputs */

const en_organizer_share_back = /** @type {(inputs: Organizer_Share_BackInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Back to ${i?.name}`)
};

/** @type {(inputs: Organizer_Share_BackInputs) => LocalizedString} */
const hi_organizer_share_back = en_organizer_share_back;

/**
* | output |
* | --- |
* | "Back to {name}" |
*
* @param {Organizer_Share_BackInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_back = /** @type {((inputs: Organizer_Share_BackInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_BackInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_back(inputs)
	return en_organizer_share_back(inputs)
});