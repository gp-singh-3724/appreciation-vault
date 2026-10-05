/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Progress_The_People_You_AskedInputs */

const en_organizer_progress_the_people_you_asked = /** @type {(inputs: Organizer_Progress_The_People_You_AskedInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`The people you asked`)
};

/** @type {(inputs: Organizer_Progress_The_People_You_AskedInputs) => LocalizedString} */
const hi_organizer_progress_the_people_you_asked = en_organizer_progress_the_people_you_asked;

/**
* | output |
* | --- |
* | "The people you asked" |
*
* @param {Organizer_Progress_The_People_You_AskedInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_progress_the_people_you_asked = /** @type {((inputs?: Organizer_Progress_The_People_You_AskedInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Progress_The_People_You_AskedInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_progress_the_people_you_asked(inputs)
	return en_organizer_progress_the_people_you_asked(inputs)
});