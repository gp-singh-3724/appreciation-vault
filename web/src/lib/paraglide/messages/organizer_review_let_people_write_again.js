/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Review_Let_People_Write_AgainInputs */

const en_organizer_review_let_people_write_again = /** @type {(inputs: Organizer_Review_Let_People_Write_AgainInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Let people write again`)
};

/** @type {(inputs: Organizer_Review_Let_People_Write_AgainInputs) => LocalizedString} */
const hi_organizer_review_let_people_write_again = en_organizer_review_let_people_write_again;

/**
* | output |
* | --- |
* | "Let people write again" |
*
* @param {Organizer_Review_Let_People_Write_AgainInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_review_let_people_write_again = /** @type {((inputs?: Organizer_Review_Let_People_Write_AgainInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Review_Let_People_Write_AgainInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_review_let_people_write_again(inputs)
	return en_organizer_review_let_people_write_again(inputs)
});