/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Contribute_Undo_NoteInputs */

const en_contribute_undo_note = /** @type {(inputs: Contribute_Undo_NoteInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`That link is the only way back to what you wrote, and anyone who has it can take it back. Keep it to yourself.`)
};

const hi_contribute_undo_note = /** @type {(inputs: Contribute_Undo_NoteInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`आपने जो लिखा है, उस तक वापस पहुँचने का यही एक रास्ता है। यह लिंक जिसके पास होगा, उसके हाथ में इसे वापस लेने का रास्ता भी होगा — इसलिए इसे अपने पास ही रखिए।`)
};

/**
* | output |
* | --- |
* | "That link is the only way back to what you wrote, and anyone who has it can take it back. Keep it to yourself." |
*
* @param {Contribute_Undo_NoteInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const contribute_undo_note = /** @type {((inputs?: Contribute_Undo_NoteInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Contribute_Undo_NoteInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_contribute_undo_note(inputs)
	return en_contribute_undo_note(inputs)
});