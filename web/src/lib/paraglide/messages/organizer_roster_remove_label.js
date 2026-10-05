/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{ name: NonNullable<unknown> }} Organizer_Roster_Remove_LabelInputs */

const en_organizer_roster_remove_label = /** @type {(inputs: Organizer_Roster_Remove_LabelInputs) => LocalizedString} */ (i) => {
	return /** @type {LocalizedString} */ (`Remove ${i?.name}`)
};

/** @type {(inputs: Organizer_Roster_Remove_LabelInputs) => LocalizedString} */
const hi_organizer_roster_remove_label = en_organizer_roster_remove_label;

/**
* | output |
* | --- |
* | "Remove {name}" |
*
* @param {Organizer_Roster_Remove_LabelInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_roster_remove_label = /** @type {((inputs: Organizer_Roster_Remove_LabelInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Roster_Remove_LabelInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_roster_remove_label(inputs)
	return en_organizer_roster_remove_label(inputs)
});