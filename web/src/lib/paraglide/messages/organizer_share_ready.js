/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Organizer_Share_ReadyInputs */

const en_organizer_share_ready = /** @type {(inputs: Organizer_Share_ReadyInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`${i?.name}'s collection is ready. It needs a link before anyone can write.`)
};

/** @type {(inputs: Organizer_Share_ReadyInputs) => LocalizedString} */
const hi_organizer_share_ready = en_organizer_share_ready;

/**
* | output |
* | --- |
* | "{name}'s collection is ready. It needs a link before anyone can write." |
*
* @param {Organizer_Share_ReadyInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_ready = /** @type {((inputs: Organizer_Share_ReadyInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_ReadyInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_ready(inputs)
	return en_organizer_share_ready(inputs)
});