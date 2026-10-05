/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Organizer_Share_LedeInputs */

const en_organizer_share_lede = /** @type {(inputs: Organizer_Share_LedeInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Whoever opens it can write something for ${i?.name} in about two minutes. They never sign in and they never make an account.`)
};

/** @type {(inputs: Organizer_Share_LedeInputs) => LocalizedString} */
const hi_organizer_share_lede = en_organizer_share_lede;

/**
* | output |
* | --- |
* | "Whoever opens it can write something for {name} in about two minutes. They never sign in and they never make an account." |
*
* @param {Organizer_Share_LedeInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_lede = /** @type {((inputs: Organizer_Share_LedeInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_LedeInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_lede(inputs)
	return en_organizer_share_lede(inputs)
});