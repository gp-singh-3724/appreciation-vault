/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_New_Label_Who_This_Collection_Is_ForInputs */

const en_organizer_new_label_who_this_collection_is_for = /** @type {(inputs: Organizer_New_Label_Who_This_Collection_Is_ForInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Who this collection is for`)
};

/** @type {(inputs: Organizer_New_Label_Who_This_Collection_Is_ForInputs) => LocalizedString} */
const hi_organizer_new_label_who_this_collection_is_for = en_organizer_new_label_who_this_collection_is_for;

/**
* | output |
* | --- |
* | "Who this collection is for" |
*
* @param {Organizer_New_Label_Who_This_Collection_Is_ForInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_new_label_who_this_collection_is_for = /** @type {((inputs?: Organizer_New_Label_Who_This_Collection_Is_ForInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_New_Label_Who_This_Collection_Is_ForInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_new_label_who_this_collection_is_for(inputs)
	return en_organizer_new_label_who_this_collection_is_for(inputs)
});