/**
 * What language is this message actually in?
 *
 * `item.body_lang` is not decoration. It is:
 *
 *   · the ONLY selector for the reading face on Android (`DESIGN.md` §4.1 — a
 *     Devanagari line box is taller than a Latin one and needs its own size and
 *     leading, and a Hindi message rendered at Latin metrics is the exact
 *     failure that section exists to prevent);
 *   · `lang=` on the card, and therefore what a screen reader switches voice on,
 *     in the recipient's own vault and in the archive they export;
 *   · the corpus label for Stage 0 — the only record of what script people
 *     actually wrote in, which is the thing that decides whether Punjabi and
 *     Tamil catalogues are worth building (`PROMPTS.md` §6).
 *
 * It used to be stamped `getLocale()`: the *UI* locale of the page the
 * contributor happened to be served. In production that could only ever emit
 * `en`, so every Devanagari message written on the web was labelled English,
 * for good. `body` is plaintext jsonb today and a backfill is still possible;
 * once `TECH.md` §6's reseal into `body_sealed` lands, nobody can ever look at
 * these rows again to correct them.
 *
 * ── The rule ──────────────────────────────────────────────────────────────
 *
 * THE SCRIPT THAT WAS TYPED DECIDES, per field, by codepoint count. The UI
 * locale is the fallback and nothing more.
 *
 * HINGLISH IN LATIN SCRIPT RESOLVES TO THE UI LOCALE — normally `en` — AND THAT
 * IS THE CORRECT ANSWER, not a limitation. "Mummy, aap ne mujhe" set in a Hindi
 * face is wrong twice over: the glyphs are Latin, and a Latin-metrics line is
 * what that text wants. The only thing the stamp promises is "which script do
 * these words need", and for Latin-script Hindi the honest answer is Latin.
 *
 * Devanagari cannot be resolved past `hi` from codepoints alone (Marathi and
 * Nepali share the script), and it is not worth guessing: `hi` picks the right
 * face, and every Devanagari-family tag already selects the same one downstream.
 *
 * ── The other half: the face at render ───────────────────────────────────
 *
 * The same function fixes the rows that were already written with `en` on them,
 * because the words themselves are still the evidence. On the web, where both
 * body fields are in hand at render time, a message card picks its face from
 * the TEXT and falls back to the stored stamp:
 *
 *   const lang = bodyLangFrom([message.whatHappened, message.whyItMattered],
 *                             message.bodyLang);
 *
 * and uses that for `lang=` and for the Devanagari token branch. That is a
 * change inside `$lib/components/reveal/MessageCard.svelte` and
 * `$lib/components/organizer/MessageCard.svelte`, which are not this change's
 * files; on Android the stored stamp is the only selector there is, which is why
 * stamping it correctly at write time is the urgent half.
 *
 * NO IMPORTS, on purpose — same reason as `nudge.ts` and `draft.ts`: `node
 * --test` loads this file directly, so the rule that decides a permanent
 * database stamp is testable with nothing but the runtime already installed.
 * (When the reader adopts it this belongs in `$lib/`, not under `contribute/`;
 * the contributor flow is just where the one caller lives today.)
 */

/** The tag written to `item.body_lang`, or null when no Indic script was typed. */
export type IndicBodyLang = 'hi' | 'pa' | 'ta';

/**
 * Scripts this product has a face and a reason for (`FONTS.md`, `DESIGN.md`
 * §4.1): the three Indic scripts the pilot families write in, plus Latin, which
 * is counted so that a mostly-English message with one Devanagari word in it
 * does not get stamped Hindi.
 *
 * Ranges are deliberately narrow and include the extension blocks, because the
 * vowel signs, nukta and the danda all live above the main block and a message
 * is mostly marks by volume.
 */
const SCRIPT_RANGES = {
	hi: [
		[0x0900, 0x097f], // Devanagari
		[0xa8e0, 0xa8ff], // Devanagari Extended
		[0x11b00, 0x11b5f] // Devanagari Extended-A
	],
	pa: [[0x0a00, 0x0a7f]], // Gurmukhi
	ta: [
		[0x0b80, 0x0bff], // Tamil
		[0x11fc0, 0x11fff] // Tamil Supplement
	],
	latin: [
		[0x0041, 0x005a],
		[0x0061, 0x007a],
		[0x00c0, 0x024f] // Latin-1 Supplement letters through Latin Extended-B
	]
} as const satisfies Record<string, readonly (readonly [number, number])[]>;

type ScriptName = keyof typeof SCRIPT_RANGES;

const SCRIPT_NAMES = Object.keys(SCRIPT_RANGES) as ScriptName[];

function scriptOf(codePoint: number): ScriptName | null {
	for (const name of SCRIPT_NAMES) {
		for (const [lo, hi] of SCRIPT_RANGES[name]) {
			if (codePoint >= lo && codePoint <= hi) return name;
		}
	}
	return null;
}

/**
 * The script most of one field is written in, or null if it carries no letters
 * this product knows about (digits, emoji, punctuation and whitespace are not
 * evidence of anything).
 *
 * Plurality, not majority: "आप" plus four English words is still a Devanagari
 * message as far as the face is concerned.
 *
 * A TIE GOES TO THE INDIC SCRIPT, and that asymmetry is deliberate. A Devanagari
 * face sets the Latin words in a mixed message perfectly well; a Latin face hits
 * the first Devanagari cluster and falls through to whatever the system has,
 * mid-message, which is precisely the break `DESIGN.md` §4.1 forbids. So when
 * the evidence is even, the stamp errs toward the script that cannot be faked.
 */
export function dominantScript(text: string): ScriptName | null {
	const counts = new Map<ScriptName, number>();
	for (const character of text) {
		const codePoint = character.codePointAt(0);
		if (codePoint === undefined) continue;
		const script = scriptOf(codePoint);
		if (!script) continue;
		counts.set(script, (counts.get(script) ?? 0) + 1);
	}

	let winner: ScriptName | null = null;
	let best = 0;
	// `>` plus `latin` being LAST in SCRIPT_RANGES is the whole tie rule: an
	// Indic script already holding the count keeps it against an equal Latin one.
	for (const name of SCRIPT_NAMES) {
		const count = counts.get(name) ?? 0;
		if (count > best) {
			winner = name;
			best = count;
		}
	}
	return winner;
}

/** The Indic script of one field, or null for Latin-only / empty text. */
export function indicScriptOfField(text: string): IndicBodyLang | null {
	const script = dominantScript(text);
	return script === null || script === 'latin' ? null : script;
}

/**
 * The stamp for a submission.
 *
 * Fields are considered in the order they were written, and the FIRST one that
 * is dominantly in an Indic script decides. Field 1 is the fact and is never
 * empty (it is the one thing `submit_contribution` requires), so it leads; a
 * contributor who writes the event in English and then breaks into Devanagari
 * for what it meant has still written a message that needs the Devanagari face.
 *
 * `fallback` is the UI locale and is used only when nothing in the message says
 * otherwise. It is passed in rather than read here so this file stays
 * import-free and so the caller's locale resolution is visible at the call site.
 */
export function bodyLangFrom(fields: readonly string[], fallback: string): string {
	for (const field of fields) {
		const indic = indicScriptOfField(field);
		if (indic) return indic;
	}
	const trimmed = fallback.trim();
	return trimmed.length > 0 ? trimmed : 'en';
}
