/* GENERATED FILE - DO NOT EDIT.
 *
 * Source of truth: shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt
 * Regenerate:      AV_CRISIS_EMIT=1 ./gradlew :shared:allTests
 * Verify:          ./gradlew :shared:allTests   (CrisisDirectoryEmitTest)
 *
 * These are crisis helplines. Every claim in here — the number, the hours, the
 * keyword — was read off the organisation's own page on a recorded date, and the
 * dates and pages live on the Kotlin rows, with the release gate in
 * docs/RELEASE.md §1. Rows nobody could verify are withheld at the source and are
 * not in this file at all; their ids are listed at the bottom so the web tests can
 * prove the two sides describe the same directory.
 *
 * A hand edit here is reverted by the next regeneration and fails the build until
 * then. Edit the Kotlin.
 */

/** The regions this directory has a list for, in authored order. */
export type CrisisRegionId =
	| 'INDIA'
	| 'UNITED_STATES'
	| 'UNITED_KINGDOM'
	| 'CANADA'
	| 'AUSTRALIA'
	| 'NEW_ZEALAND'
	| 'IRELAND'
	| 'SINGAPORE'
	| 'INTERNATIONAL';

/** ISO-3166 alpha-2, or null for the worldwide list. */
export type CrisisRegionCountry = string | null;

/**
 * How to reach a resource. One arm is set, never two.
 *
 * `phone` is handed to the dialer by a `tel:` link and the person presses call; `sms`
 * prefills the keyword and the person presses send; `web` opens in a new tab and never
 * in an embedded frame. There is deliberately no email arm.
 */
export type CrisisContact =
	| { readonly kind: 'phone'; readonly number: string }
	| { readonly kind: 'sms'; readonly number: string; readonly keyword: string }
	| { readonly kind: 'web'; readonly url: string };

/**
 * One place to reach. No severity, no priority, no icon and no colour: every row renders
 * identically, in the authored order.
 */
export interface CrisisResource {
	/** Stable, for tests and the quarterly re-verification pass. Never shown. */
	readonly id: string;
	readonly name: string;
	readonly description: string;
	/** Hours as a caller experiences them, not as a press release states them. */
	readonly availability: string;
	readonly contact: CrisisContact;
}

export interface CrisisRegionListing {
	readonly region: CrisisRegionId;
	readonly country: CrisisRegionCountry;
	/** The worldwide directories are already appended, to every region. */
	readonly resources: readonly CrisisResource[];
	/** Rendered as one quiet closing sentence, never as a row and never first. */
	readonly emergencyNumber: string;
}

export const CRISIS_REGIONS: readonly CrisisRegionId[] = [
	'INDIA',
	'UNITED_STATES',
	'UNITED_KINGDOM',
	'CANADA',
	'AUSTRALIA',
	'NEW_ZEALAND',
	'IRELAND',
	'SINGAPORE',
	'INTERNATIONAL',
];

export const CRISIS_LISTINGS: Readonly<Record<CrisisRegionId, CrisisRegionListing>> = {
	INDIA: {
		region: 'INDIA',
		country: 'IN',
		emergencyNumber: '112',
		resources: [
			{
				id: 'in-aasra',
				name: 'AASRA',
				description: 'Volunteers who listen, without judgement and without advice you did not ask for.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '+912227546669' }
			},
			{
				id: 'in-vandrevala',
				name: 'Vandrevala Foundation',
				description: 'Counsellors on the phone, free, anywhere in India.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '+919999666555' }
			},
			{
				id: 'in-icall',
				name: 'iCall',
				description: 'Trained counsellors at TISS. Good if you would rather talk than be talked to.',
				availability: 'Monday to Saturday, 8am to 9pm',
				contact: { kind: 'phone', number: '+919152987821' }
			},
			{
				id: 'in-sneha',
				name: 'SNEHA, Chennai',
				description: 'Volunteers who sit with people in despair.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '+914424640050' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	UNITED_STATES: {
		region: 'UNITED_STATES',
		country: 'US',
		emergencyNumber: '911',
		resources: [
			{
				id: 'us-988',
				name: '988 Suicide & Crisis Lifeline',
				description: 'Call or text. Free and confidential, anywhere in the US.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '988' }
			},
			{
				id: 'us-crisis-text-line',
				name: 'Crisis Text Line',
				description: 'If you would rather write than speak.',
				availability: 'Day and night',
				contact: { kind: 'sms', number: '741741', keyword: 'HOME' }
			},
			{
				id: 'us-trevor',
				name: 'The Trevor Project',
				description: 'For LGBTQ young people, by people who have been there.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '18664887386' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	UNITED_KINGDOM: {
		region: 'UNITED_KINGDOM',
		country: 'GB',
		emergencyNumber: '999',
		resources: [
			{
				id: 'uk-samaritans',
				name: 'Samaritans',
				description: 'Someone will listen for as long as you want to talk. Free from any phone.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '116123' }
			},
			{
				id: 'uk-shout',
				name: 'Shout',
				description: 'A text conversation with a trained volunteer.',
				availability: 'Day and night',
				contact: { kind: 'sms', number: '85258', keyword: 'SHOUT' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	CANADA: {
		region: 'CANADA',
		country: 'CA',
		emergencyNumber: '911',
		resources: [
			{
				id: 'ca-988',
				name: '9-8-8 Suicide Crisis Helpline',
				description: 'Call or text, in English or French.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '988' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	AUSTRALIA: {
		region: 'AUSTRALIA',
		country: 'AU',
		emergencyNumber: '000',
		resources: [
			{
				id: 'au-lifeline',
				name: 'Lifeline',
				description: 'Crisis support and someone to talk to, anywhere in Australia.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '131114' }
			},
			{
				id: 'au-beyond-blue',
				name: 'Beyond Blue',
				description: 'For anxiety, depression and the long flat stretches.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '1300224636' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	NEW_ZEALAND: {
		region: 'NEW_ZEALAND',
		country: 'NZ',
		emergencyNumber: '111',
		resources: [
			{
				id: 'nz-1737',
				name: '1737',
				description: 'Free call or text with a trained counsellor.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '1737' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	IRELAND: {
		region: 'IRELAND',
		country: 'IE',
		emergencyNumber: '112',
		resources: [
			{
				id: 'ie-samaritans',
				name: 'Samaritans',
				description: 'Someone will listen for as long as you want to talk. Free from any phone.',
				availability: 'Day and night',
				contact: { kind: 'phone', number: '116123' }
			},
			{
				id: 'ie-text-about-it',
				name: 'Text About It',
				description: 'A text conversation with a trained volunteer.',
				availability: 'Day and night',
				contact: { kind: 'sms', number: '50808', keyword: 'TALK' }
			},
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	SINGAPORE: {
		region: 'SINGAPORE',
		country: 'SG',
		emergencyNumber: '995',
		resources: [
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
	INTERNATIONAL: {
		region: 'INTERNATIONAL',
		country: null,
		emergencyNumber: '112',
		resources: [
			{
				id: 'find-a-helpline',
				name: 'Find a Helpline',
				description: 'Free, confidential helplines near you, by phone, text or chat.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://findahelpline.com' }
			},
			{
				id: 'befrienders-worldwide',
				name: 'Befrienders Worldwide',
				description: 'A directory of emotional-support centres run by volunteers.',
				availability: 'Opens in your browser',
				contact: { kind: 'web', url: 'https://www.befrienders.org' }
			},
		]
	},
};

/**
 * IANA time zone to region. The web vault has no SIM to ask and asks for no location
 * permission, reads no country header and does no IP lookup, so the clock is the signal —
 * see CrisisRegion.forTimeZone in the Kotlin for the argument. Not exhaustive on purpose:
 * an unlisted zone falls to INTERNATIONAL, which is a real list of worldwide directories.
 */
export const CRISIS_TIME_ZONES: Readonly<Record<string, CrisisRegionId>> = {
	'Asia/Kolkata': 'INDIA',
	'Asia/Calcutta': 'INDIA',
	'America/New_York': 'UNITED_STATES',
	'America/Detroit': 'UNITED_STATES',
	'America/Chicago': 'UNITED_STATES',
	'America/Menominee': 'UNITED_STATES',
	'America/Denver': 'UNITED_STATES',
	'America/Boise': 'UNITED_STATES',
	'America/Phoenix': 'UNITED_STATES',
	'America/Los_Angeles': 'UNITED_STATES',
	'America/Anchorage': 'UNITED_STATES',
	'America/Juneau': 'UNITED_STATES',
	'America/Sitka': 'UNITED_STATES',
	'America/Metlakatla': 'UNITED_STATES',
	'America/Yakutat': 'UNITED_STATES',
	'America/Nome': 'UNITED_STATES',
	'America/Adak': 'UNITED_STATES',
	'America/Puerto_Rico': 'UNITED_STATES',
	'Pacific/Honolulu': 'UNITED_STATES',
	'Europe/London': 'UNITED_KINGDOM',
	'Europe/Belfast': 'UNITED_KINGDOM',
	'Europe/Jersey': 'UNITED_KINGDOM',
	'Europe/Guernsey': 'UNITED_KINGDOM',
	'Europe/Isle_of_Man': 'UNITED_KINGDOM',
	'America/St_Johns': 'CANADA',
	'America/Halifax': 'CANADA',
	'America/Glace_Bay': 'CANADA',
	'America/Moncton': 'CANADA',
	'America/Goose_Bay': 'CANADA',
	'America/Blanc-Sablon': 'CANADA',
	'America/Toronto': 'CANADA',
	'America/Nipigon': 'CANADA',
	'America/Thunder_Bay': 'CANADA',
	'America/Atikokan': 'CANADA',
	'America/Iqaluit': 'CANADA',
	'America/Pangnirtung': 'CANADA',
	'America/Winnipeg': 'CANADA',
	'America/Rainy_River': 'CANADA',
	'America/Resolute': 'CANADA',
	'America/Rankin_Inlet': 'CANADA',
	'America/Regina': 'CANADA',
	'America/Swift_Current': 'CANADA',
	'America/Edmonton': 'CANADA',
	'America/Cambridge_Bay': 'CANADA',
	'America/Yellowknife': 'CANADA',
	'America/Inuvik': 'CANADA',
	'America/Creston': 'CANADA',
	'America/Dawson_Creek': 'CANADA',
	'America/Fort_Nelson': 'CANADA',
	'America/Vancouver': 'CANADA',
	'America/Whitehorse': 'CANADA',
	'America/Dawson': 'CANADA',
	'Pacific/Auckland': 'NEW_ZEALAND',
	'Pacific/Chatham': 'NEW_ZEALAND',
	'Europe/Dublin': 'IRELAND',
	'Asia/Singapore': 'SINGAPORE',
};

/** Tried before the exact map. `Australia/…` is a dozen zones and one country. */
export const CRISIS_TIME_ZONE_PREFIXES: readonly (readonly [string, CrisisRegionId])[] = [
	['Australia/', 'AUSTRALIA'],
	['America/Indiana/', 'UNITED_STATES'],
	['America/Kentucky/', 'UNITED_STATES'],
	['America/North_Dakota/', 'UNITED_STATES'],
];

/**
 * In the Kotlin, on no screen: nobody has been able to read these rows' claims off the
 * organisation's own page. Ids only — the numbers are not in this file. A web test asserts
 * this list and the shipped ids together account for every row in the Kotlin.
 */
export const CRISIS_WITHHELD_IDS: readonly string[] = [
	'in-tele-manas',
	'in-kiran',
	'sg-sos',
];
