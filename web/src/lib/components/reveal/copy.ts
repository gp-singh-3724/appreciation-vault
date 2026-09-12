/**
 * The words the reveal and the web vault say.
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
import { m } from '$lib/paraglide/messages.js';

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
	return `${m.reveal_sound()} · ${enabled ? m.reveal_sound_on() : m.reveal_sound_off()}`;
}
