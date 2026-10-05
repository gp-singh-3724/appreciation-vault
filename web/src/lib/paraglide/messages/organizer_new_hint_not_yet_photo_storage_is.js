/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Hint_Not_Yet_Photo_Storage_IsInputs */

const en_organizer_new_hint_not_yet_photo_storage_is = /** @type {(inputs: Organizer_New_Hint_Not_Yet_Photo_Storage_IsInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Not yet. Photo storage is not connected in this build, so this would go nowhere. It is here so you can see where it will live; you will be able to add one later without redoing anything.`)
};

/** @type {(inputs: Organizer_New_Hint_Not_Yet_Photo_Storage_IsInputs) => LocalizedString} */
const hi_organizer_new_hint_not_yet_photo_storage_is = en_organizer_new_hint_not_yet_photo_storage_is;

/**
* | output |
* | --- |
* | "Not yet. Photo storage is not connected in this build, so this would go nowhere. It is here so you can see where it will live; you will be able to add one la..." |
*
* @param {Organizer_New_Hint_Not_Yet_Photo_Storage_IsInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_hint_not_yet_photo_storage_is = /** @type {((inputs?: Organizer_New_Hint_Not_Yet_Photo_Storage_IsInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Hint_Not_Yet_Photo_Storage_IsInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_hint_not_yet_photo_storage_is(inputs)
	return en_organizer_new_hint_not_yet_photo_storage_is(inputs)
});