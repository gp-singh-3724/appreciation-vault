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
 * ── THE PLAIN STRINGS MOVED TO `messages/*.json` ──
 * They were here because the catalogue is one shared file per locale and the
 * milestone that wrote them had several people editing at once. That reason
 * expired; the move was mechanical and changed no behaviour.
 *
 * What is LEFT here is the part a catalogue cannot hold: sentences this module
 * composes from pieces — a list of names, a count spelled as a word, a
 * conjunction — where the word order and the agreement differ per language.
 *
 * ── THE TWO-LOCALE CEILING THAT REMAINS, AND WHERE IT IS ──
 * `locale()` below answers 'hi' or 'en' and nothing else, so a third language
 * added to `settings.json` renders THIS FILE in English while the rest of the
 * product speaks the new language — silently, which is the failure
 * `messages-parity.test.mts` exists to stop for plain copy and cannot see here.
 *
 * It is one site rather than twenty-six, which is the point of the move. The
 * fix when a third language lands is to template the frames instead of
 * branching on the language: a message taking `{list}` and `{count}` puts the
 * word order inside the translation, where it belongs, rather than inside an
 * `if`. Plurals are the part that will not template cleanly — English needs
 * other/others, and Arabic needs six forms — so that is the piece to design
 * rather than port. GLOBAL.md §2.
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
import { m } from '$lib/paraglide/messages.js';
import { reachFor, type CrisisRegionId, type CrisisResource } from './region';

type Locale = 'en' | 'hi';

function locale(): Locale {
	return getLocale() === 'hi' ? 'hi' : 'en';
}

/** "If someone is in danger right now, call 112." One sentence, closing, never a row. */
export function emergencySentence(number: string): string {
	return `${m.crisis_emergency_lead()} ${number}.`;
}

/** The verb a row opens with. Three kinds of contact, three words, nothing else. */
function actionLabel(kind: CrisisResource['contact']['kind']): string {
	if (kind === 'phone') return m.crisis_action_call();
	if (kind === 'sms') return m.crisis_action_text();
	return m.crisis_action_open();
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
