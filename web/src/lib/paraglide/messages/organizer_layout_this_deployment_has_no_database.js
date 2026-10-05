/* eslint-disable */
import { getLocale, experimentalStaticLocale } from '../runtime.js';

/** @typedef {import('../runtime.js').LocalizedString} LocalizedString */

/** @typedef {{}} Organizer_Layout_This_Deployment_Has_No_DatabaseInputs */

const en_organizer_layout_this_deployment_has_no_database = /** @type {(inputs: Organizer_Layout_This_Deployment_Has_No_DatabaseInputs) => LocalizedString} */ () => {
	return /** @type {LocalizedString} */ (`This deployment has no database configured, so nothing here can load. Set`)
};

/** @type {(inputs: Organizer_Layout_This_Deployment_Has_No_DatabaseInputs) => LocalizedString} */
const hi_organizer_layout_this_deployment_has_no_database = en_organizer_layout_this_deployment_has_no_database;

/**
* | output |
* | --- |
* | "This deployment has no database configured, so nothing here can load. Set" |
*
* @param {Organizer_Layout_This_Deployment_Has_No_DatabaseInputs} inputs
* @param {{ locale?: "en" | "hi" }} options
* @returns {LocalizedString}
*/
export const organizer_layout_this_deployment_has_no_database = /** @type {((inputs?: Organizer_Layout_This_Deployment_Has_No_DatabaseInputs, options?: { locale?: "en" | "hi" }) => LocalizedString) & import('../runtime.js').MessageMetadata<Organizer_Layout_This_Deployment_Has_No_DatabaseInputs, { locale?: "en" | "hi" }, {}>} */ ((inputs = {}, options = {}) => {
	const locale = experimentalStaticLocale ?? options.locale ?? getLocale()
	if (locale === "hi") return hi_organizer_layout_this_deployment_has_no_database(inputs)
	return en_organizer_layout_this_deployment_has_no_database(inputs)
});