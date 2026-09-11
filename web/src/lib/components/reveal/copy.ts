/**
 * The words the reveal and the web vault say.
 *
 * ── WHY THIS IS NOT IN `messages/*.json` (yet) ──
 * The paraglide catalogue is a single shared file per locale and this milestone
 * has several people writing at once; these strings live beside the components
 * that own them so two concurrent edits cannot collide in one JSON file. The
 * keys below are named exactly as they should be when they are lifted into
 * `messages/en.json` and `messages/hi.json` — that move is mechanical and
 * changes no behaviour. Locale resolution already goes through paraglide's
 * runtime, so there is no second locale mechanism here.
 *
 * ── THE TWO RULES THESE STRINGS OBEY ──
 *
 * 1. NO NUMERALS. DESIGN.md §13: "No counters, streaks or badges. A number
 *    turns love into a score." `"6 messages"` is forbidden; "six people have
 *    written for you" is fine, because it is a sentence rather than a score. So
 *    every count in here is spelled as a word, and above twelve it stops being
 *    a count at all ("and some others"). There is no numeral anywhere in the
 *    reveal, the stack, or the vault.
 *
 * 2. HINDI VERBS AGREE WITH AN INANIMATE NOUN, NEVER WITH THE PERSON.
 *    PROMPTS.md §6.1 makes this a standing rule for every translated string in
 *    the product, not just the five anchors: it is what lets one string be
 *    grammatical for any recipient without storing a gender.
 *      "…ने आपके लिए कुछ लिखा है"  — लिखा agrees with कुछ, not with the writer.
 *      "ये अब आपके हैं"           — agrees with the messages, not the reader.
 *      "जब भी मन हो, ये यहीं मिलेंगे" — मिलेंगे agrees with ये.
 *    Do not "improve" these into something that agrees with a person.
 */

import { getLocale } from '$lib/paraglide/runtime';

type Locale = 'en' | 'hi';

function locale(): Locale {
	return getLocale() === 'hi' ? 'hi' : 'en';
}

/**
 * Counts as words, never as digits. The list stops at twelve on purpose: past
 * that the sentence reads as an inventory, and an inventory of who loves you is
 * the score DESIGN.md §13 forbids.
 */
const NUMBER_WORDS: Record<Locale, readonly string[]> = {
	en: [
		'zero',
		'one',
		'two',
		'three',
		'four',
		'five',
		'six',
		'seven',
		'eight',
		'nine',
		'ten',
		'eleven',
		'twelve'
	],
	hi: [
		'शून्य',
		'एक',
		'दो',
		'तीन',
		'चार',
		'पाँच',
		'छह',
		'सात',
		'आठ',
		'नौ',
		'दस',
		'ग्यारह',
		'बारह'
	]
};

function numberWord(value: number, lang: Locale): string | null {
	const words = NUMBER_WORDS[lang];
	return value >= 0 && value < words.length ? (words[value] ?? null) : null;
}

/**
 * "Priya, Arjun and Sana" / "प्रिया, अर्जुन और साना".
 *
 * `conjoin` is false when an "and three others" clause follows, so the sentence
 * reads as design/Main.dc.html has it — "Priya, Arjun, your mother and three
 * others" — rather than with two conjunctions in a row.
 */
function joinNames(names: readonly string[], lang: Locale, conjoin: boolean): string {
	const and = lang === 'hi' ? 'और' : 'and';
	if (names.length === 0) return '';
	if (names.length === 1) return names[0] as string;
	if (!conjoin) return names.join(', ');
	const head = names.slice(0, -1).join(', ');
	return `${head} ${and} ${names[names.length - 1]}`;
}

/**
 * The sealed line: who wrote, in words.
 * design/Main.dc.html — "Priya, Arjun, your mother and three others wrote
 * something for you."
 */
export function sealedLine(names: readonly string[], otherCount: number): string {
	const lang = locale();
	const others = Math.max(0, Math.trunc(otherCount));
	const list = joinNames(names, lang, others === 0);
	const word = numberWord(others, lang);

	if (lang === 'hi') {
		/*
		 * Draft Hindi, needing the same native check PROMPTS.md §6 asks for.
		 * "…ने आपके लिए कुछ लिखा है" — लिखा agrees with कुछ, an inanimate noun, so
		 * one string is grammatical whoever wrote and whoever is reading (§6.1).
		 */
		if (names.length === 0) {
			const many = word ?? 'कई';
			return `${many} लोगों ने आपके लिए कुछ लिखा है।`;
		}
		if (others === 0) return `${list} ने आपके लिए कुछ लिखा है।`;
		const tail = word ? `${word} अन्य लोगों` : 'कुछ अन्य लोगों';
		return `${list} और ${tail} ने आपके लिए कुछ लिखा है।`;
	}

	if (names.length === 0) {
		const many = word ?? 'Several';
		const capitalised = many.charAt(0).toUpperCase() + many.slice(1);
		return `${capitalised} people wrote something for you.`;
	}
	if (others === 0) return `${list} wrote something for you.`;
	const tail = word ? `${word} ${others === 1 ? 'other' : 'others'}` : 'some others';
	return `${list} and ${tail} wrote something for you.`;
}

const STRINGS = {
	en: {
		reveal_open: 'Open',
		reveal_advance: 'Show the next message',
		reveal_settled_title: 'These are yours now.',
		reveal_settled_body: 'They will be here whenever you want them.',
		reveal_settled_vault: 'Open your vault',
		/*
		 * The one way out of the web and into the app. Phrased as a place to go,
		 * like the vault link above it — never as a task, never with a badge.
		 */
		reveal_settled_keep: 'Keep these in the app',
		reveal_sound: 'Sound',
		reveal_sound_on: 'on',
		reveal_sound_off: 'off',
		reveal_stack_label: 'The messages still to read',
		reveal_reading_label: 'A message',
		reveal_noscript:
			'This page needs JavaScript to open. Nothing has been lost — the messages are still here.',
		vault_previous: 'Previous message',
		vault_next: 'Next message',
		vault_reader_label: 'Your messages, one at a time',
		vault_intro: 'One at a time. They are not going anywhere.',
		/*
		 * A real link the server could not render completely — a key that would
		 * not open, the database unreachable. Distinct from "not valid" on
		 * purpose: someone told their link is invalid on their birthday has no
		 * reason to try again in five minutes. Nothing is lost; say so.
		 */
		link_not_right_now:
			'This cannot be opened right now. Nothing has been lost — give it a few minutes and try the link again.',
		link_too_many:
			'This link has been opened a lot in the last few minutes. Wait a little and try again.'
	},
	hi: {
		reveal_open: 'खोलिए',
		reveal_advance: 'अगला संदेश दिखाइए',
		reveal_settled_title: 'ये अब आपके हैं।',
		reveal_settled_body: 'जब भी मन हो, ये यहीं मिलेंगे।',
		reveal_settled_vault: 'अपना वॉल्ट खोलिए',
		// "इन्हें … रखिए" — इन्हें is the messages, so nothing agrees with the reader (§6.1).
		reveal_settled_keep: 'इन्हें ऐप में रखिए',
		reveal_sound: 'आवाज़',
		reveal_sound_on: 'चालू',
		reveal_sound_off: 'बंद',
		reveal_stack_label: 'अभी और संदेश बाक़ी हैं',
		reveal_reading_label: 'एक संदेश',
		// "कुछ भी खोया नहीं" — खोया agrees with कुछ, not with a person (§6.1).
		reveal_noscript:
			'यह पन्ना खोलने के लिए JavaScript चाहिए। कुछ भी खोया नहीं है — संदेश यहीं हैं।',
		vault_previous: 'पिछला संदेश',
		vault_next: 'अगला संदेश',
		vault_reader_label: 'आपके संदेश, एक-एक करके',
		vault_intro: 'एक बार में एक। ये कहीं नहीं जा रहे।',
		// "कुछ भी खोया नहीं" — खोया agrees with कुछ, not with a person (§6.1).
		link_not_right_now:
			'यह अभी नहीं खुल पा रहा। कुछ भी खोया नहीं है — कुछ मिनट रुककर लिंक फिर से खोलिए।',
		link_too_many: 'यह लिंक पिछले कुछ मिनटों में बहुत बार खोला गया है। थोड़ा रुककर फिर कोशिश कीजिए।'
	}
} as const satisfies Record<Locale, Record<string, string>>;

export type CopyKey = keyof (typeof STRINGS)['en'];

export function t(key: CopyKey): string {
	return STRINGS[locale()][key];
}

/**
 * The attribution rule on every card. design/Main.dc.html renders the em-dashes
 * as part of the attribution, not as a decorative divider.
 */
export function attribution(name: string): string {
	return `—— ${name}`;
}

/**
 * The sound control's label. Reads as a state, not as a toggle switch, because
 * DESIGN.md §1.2 wants nothing drawing attention to the container.
 */
export function soundLabel(enabled: boolean): string {
	return `${t('reveal_sound')} · ${enabled ? t('reveal_sound_on') : t('reveal_sound_off')}`;
}
