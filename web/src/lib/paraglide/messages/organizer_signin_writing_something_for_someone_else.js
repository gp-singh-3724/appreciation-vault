/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_Writing_Something_For_Someone_ElseInputs */

const en_organizer_signin_writing_something_for_someone_else = /** @type {(inputs: Organizer_Signin_Writing_Something_For_Someone_ElseInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`Writing something for someone else needs no account at all — whoever sent you a link can just open it.`)
};

/** @type {(inputs: Organizer_Signin_Writing_Something_For_Someone_ElseInputs) => LocalizedString} */
const hi_organizer_signin_writing_something_for_someone_else = en_organizer_signin_writing_something_for_someone_else;

/**
* | output |
* | --- |
* | "Writing something for someone else needs no account at all — whoever sent you a link can just open it." |
*
* @param {Organizer_Signin_Writing_Something_For_Someone_ElseInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_writing_something_for_someone_else = /** @type {((inputs?: Organizer_Signin_Writing_Something_For_Someone_ElseInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_Writing_Something_For_Someone_ElseInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_writing_something_for_someone_else(inputs)
	return en_organizer_signin_writing_something_for_someone_else(inputs)
});