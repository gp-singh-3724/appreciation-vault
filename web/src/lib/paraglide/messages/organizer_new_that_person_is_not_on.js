/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_That_Person_Is_Not_OnInputs */

const en_organizer_new_that_person_is_not_on = /** @type {(inputs: Organizer_New_That_Person_Is_Not_OnInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That person is not on your list any more, so nothing was created. Pick somebody from the list above, or start one for somebody else.`)
};

/** @type {(inputs: Organizer_New_That_Person_Is_Not_OnInputs) => LocalizedString} */
const hi_organizer_new_that_person_is_not_on = en_organizer_new_that_person_is_not_on;

/**
* | output |
* | --- |
* | "That person is not on your list any more, so nothing was created. Pick somebody from the list above, or start one for somebody else." |
*
* @param {Organizer_New_That_Person_Is_Not_OnInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_that_person_is_not_on = /** @type {((inputs?: Organizer_New_That_Person_Is_Not_OnInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_That_Person_Is_Not_OnInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_that_person_is_not_on(inputs)
	return en_organizer_new_that_person_is_not_on(inputs)
});