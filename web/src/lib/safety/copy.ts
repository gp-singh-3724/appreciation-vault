/**
 * The words on the crisis block in the web vault.
 *
 * ── WHERE THESE COME FROM ──
 *
 * They are not new. Every sentence here is the Android screen's, character for character, from
 * `androidApp/src/main/res/values/strings.xml` and `values-hi/strings.xml` under `crisis_*` (and
 * mirrored in `safety/CrisisCopy.kt`). The same two quiet sentences, the same closing line about
 * an emergency number. If one side is reworded, reword the other in the same commit: this screen
 * is a duty of care (`IDEA.md` §6.1), and the two platforms sounding different about it would be a
 * drift nobody notices until someone reads both.
 *
 * The region labels below are the only strings invented here, because Android has no region
 * chooser UI to borrow them from.
 *
 * ── WHY THIS IS NOT IN `messages/*.json` (yet) ──
 *
 * Exactly as `$lib/components/reveal/copy.ts` says for the reveal's strings: the paraglide
 * catalogue is one shared file per locale, several people are writing at once, and these live
 * beside the thing that owns them so two concurrent edits cannot collide in one JSON file. The
 * keys are named as they should be when they are lifted across (`crisis_*`, the same keys Android
 * already uses), locale resolution already goes through paraglide's runtime, and the move is
 * mechanical.
 *
 * ── THE HINDI IS DRAFTED, NOT REVIEWED ──
 *
 * `values-hi/strings.xml`'s own header says DRAFTED HINDI — NOT REVIEWED BY A NATIVE SPEAKER, and
 * names the crisis block as needing that read on the same pass that dials the numbers
 * (STUDY-IMPROVEMENTS item 5). The strings below inherit that status; the region labels are a
 * first draft and nothing more. Nobody outside the authoring team should see this screen in Hindi
 * until a native speaker has read it.
 *
 * ── THE FOUR RULES, UNCHANGED FROM `CrisisCopy.kt` ──
 *
 *  1. No urgency. No "immediately", no "right now" imperative, no exclamation.
 *  2. No diagnosis. The block never names what it thinks is happening to the reader.
 *  3. No permission-seeking. "You do not have to be in crisis to call" is load-bearing — the
 *     largest failure of screens like this is that people rule themselves out of them.
 *  4. No numbers as scores. `DESIGN.md` §13 applies here as everywhere: there is no count of
 *     resources, no "three helplines available". A phone number is a phone number.
 */

import { getLocale } from '$lib/paraglide/runtime';
import { reachFor, type CrisisRegionId, type CrisisResource } from './region';

type Locale = 'en' | 'hi';

function locale(): Locale {
	return getLocale() === 'hi' ? 'hi' : 'en';
}

const STRINGS = {
	en: {
		crisis_title: 'Who to call',
		crisis_intro: 'These are free, confidential, and answered by people.',
		crisis_reassurance:
			'You do not have to be in crisis to call one. Most of the people who ring are having an ordinary bad night.',
		/** Completed with the region's number: "…call 112." Never a row, never first. */
		crisis_emergency_lead: 'If someone is in danger right now, call',
		/** On the chooser. A question, not an instruction, and it names no place. */
		crisis_elsewhere: 'Somewhere else?',
		/**
		 * The verb a row opens with: "Call 988 · Day and night" (see [crisisRowLine]). Visible,
		 * not hidden — the reach string beside it is the only copy of the number a reader on a
		 * desktop, where `tel:` does nothing, has.
		 */
		crisis_action_call: 'Call',
		crisis_action_text: 'Text',
		crisis_action_open: 'Open'
	},
	hi: {
		crisis_title: 'किसे फ़ोन करें',
		crisis_intro: 'ये सब मुफ़्त हैं, बात गोपनीय रहती है, और फ़ोन कोई इंसान ही उठाता है।',
		crisis_reassurance:
			'फ़ोन करने के लिए हालत का बहुत बुरा होना ज़रूरी नहीं है। ज़्यादातर लोग बस एक ख़राब दिन के बाद फ़ोन करते हैं।',
		crisis_emergency_lead: 'अगर अभी किसी की जान ख़तरे में है, तो फ़ोन करें',
		crisis_elsewhere: 'कहीं और हैं?',
		crisis_action_call: 'फ़ोन करें',
		crisis_action_text: 'संदेश भेजें',
		crisis_action_open: 'खोलें'
	}
} as const satisfies Record<Locale, Record<string, string>>;

export type CrisisCopyKey = keyof (typeof STRINGS)['en'];

export function t(key: CrisisCopyKey): string {
	return STRINGS[locale()][key];
}

/** "If someone is in danger right now, call 112." One sentence, closing, never a row. */
export function emergencySentence(number: string): string {
	return `${t('crisis_emergency_lead')} ${number}.`;
}

/** The verb a row opens with. Three kinds of contact, three words, nothing else. */
function actionLabel(kind: CrisisResource['contact']['kind']): string {
	if (kind === 'phone') return t('crisis_action_call');
	if (kind === 'sms') return t('crisis_action_text');
	return t('crisis_action_open');
}

/**
 * What a row says: "Call +912227546669 · Day and night".
 *
 * ── THE NUMBER IS ON THE SCREEN, NOT ONLY IN THE HREF ──
 *
 * Character for character the line Android draws —
 * `CrisisResourcesScreen.CrisisRow` renders `"$verb $reach · ${resource.availability}"` as
 * visible body text and puts the same reach string in the row's `contentDescription`. This block
 * is that same screen for the recipients who have no app, and it has a reason of its own: `tel:`
 * and `sms:` are inert on a desktop, a Mac, an iPad, a locked-down work laptop, all ordinary ways
 * to open a link out of a months-old chat. A row carrying the number only inside its `href` is,
 * there, a bordered box that does nothing, with nothing on screen to write down and dial from a
 * handset — the same broken promise as a dead phone number, in miniature — and a screen reader
 * hears "Call · Day and night" and never the number at all.
 *
 * So this line is never visually hidden, and nothing here is allowed to shorten it to the name.
 */
export function crisisRowLine(resource: CrisisResource): string {
	return `${actionLabel(resource.contact.kind)} ${reachFor(resource.contact)} · ${resource.availability}`;
}

/**
 * The chooser's labels. Place names, nothing else — no flags (an emoji flag is a political claim
 * and an accessibility problem), no dial codes, no counts of what each list holds.
 */
const REGION_LABELS: Record<Locale, Record<CrisisRegionId, string>> = {
	en: {
		INDIA: 'India',
		UNITED_STATES: 'United States',
		UNITED_KINGDOM: 'United Kingdom',
		CANADA: 'Canada',
		AUSTRALIA: 'Australia',
		NEW_ZEALAND: 'New Zealand',
		IRELAND: 'Ireland',
		SINGAPORE: 'Singapore',
		INTERNATIONAL: 'Anywhere else'
	},
	hi: {
		INDIA: 'भारत',
		UNITED_STATES: 'संयुक्त राज्य अमेरिका',
		UNITED_KINGDOM: 'यूनाइटेड किंगडम',
		CANADA: 'कनाडा',
		AUSTRALIA: 'ऑस्ट्रेलिया',
		NEW_ZEALAND: 'न्यूज़ीलैंड',
		IRELAND: 'आयरलैंड',
		SINGAPORE: 'सिंगापुर',
		INTERNATIONAL: 'कहीं और'
	}
};

export function regionLabel(region: CrisisRegionId): string {
	return REGION_LABELS[locale()][region];
}
