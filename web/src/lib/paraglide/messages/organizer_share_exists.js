/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ date: NonNullable<unknown> }} Organizer_Share_ExistsInputs */

const en_organizer_share_exists = /** @type {(inputs: Organizer_Share_ExistsInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`There is a link out there already, made on ${i?.date}. It still works, and it cannot be shown again.`)
};

/** @type {(inputs: Organizer_Share_ExistsInputs) => LocalizedString} */
const hi_organizer_share_exists = en_organizer_share_exists;

/**
* | output |
* | --- |
* | "There is a link out there already, made on {date}. It still works, and it cannot be shown again." |
*
* @param {Organizer_Share_ExistsInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_exists = /** @type {((inputs: Organizer_Share_ExistsInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_ExistsInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_exists(inputs)
	return en_organizer_share_exists(inputs)
});