/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Signin_We_Could_Not_Finish_SettingInputs */

const en_organizer_signin_we_could_not_finish_setting = /** @type {(inputs: Organizer_Signin_We_Could_Not_Finish_SettingInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`We could not finish setting your account up last time. Signing in again will do it.`)
};

/** @type {(inputs: Organizer_Signin_We_Could_Not_Finish_SettingInputs) => LocalizedString} */
const hi_organizer_signin_we_could_not_finish_setting = en_organizer_signin_we_could_not_finish_setting;

/**
* | output |
* | --- |
* | "We could not finish setting your account up last time. Signing in again will do it." |
*
* @param {Organizer_Signin_We_Could_Not_Finish_SettingInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_signin_we_could_not_finish_setting = /** @type {((inputs?: Organizer_Signin_We_Could_Not_Finish_SettingInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Signin_We_Could_Not_Finish_SettingInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_signin_we_could_not_finish_setting(inputs)
	return en_organizer_signin_we_could_not_finish_setting(inputs)
});