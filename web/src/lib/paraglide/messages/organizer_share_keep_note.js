/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Share_Keep_NoteInputs */

const en_organizer_share_keep_note = /** @type {(inputs: Organizer_Share_Keep_NoteInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Keep this somewhere. It is shown once and cannot be shown again — only a fingerprint of it is kept, so nobody, including us, can read it back to you. If it goes missing you can make a new one.`)
};

/** @type {(inputs: Organizer_Share_Keep_NoteInputs) => LocalizedString} */
const hi_organizer_share_keep_note = en_organizer_share_keep_note;

/**
* | output |
* | --- |
* | "Keep this somewhere. It is shown once and cannot be shown again — only a fingerprint of it is kept, so nobody, including us, can read it back to you. If it g..." |
*
* @param {Organizer_Share_Keep_NoteInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_share_keep_note = /** @type {((inputs?: Organizer_Share_Keep_NoteInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Share_Keep_NoteInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_share_keep_note(inputs)
	return en_organizer_share_keep_note(inputs)
});