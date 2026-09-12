/**
 * The message catalogues agree, or the build fails.
 *
 * ── WHY THIS EXISTS ──
 *
 * `ci.yml`'s web job said, in a comment, that "i18n:compile is part of `check`
 * in package.json, so a missing Hindi string is a CI failure, not a runtime
 * blank." That was not true. Deleting `prompt_showed_up_title` from `hi.json` —
 * one of the five anchor titles, which `PROMPTS.md` §6 calls the most carefully
 * worded strings in the product — compiled cleanly and passed `npm run check`
 * with 987 files and 0 errors. Paraglide falls back to the base locale, so the
 * failure is silent by construction: a Hindi contributor is served the English
 * anchor and nothing anywhere says so.
 *
 * That is the exact shape of failure `build-logic/tokens/Gates.kt` exists to
 * prevent for colour — `DESIGN.md` §5.2 makes the point that a palette which
 * fails quietly must be made to fail loudly. Same argument, different asset.
 *
 * It matters more with every language added. One missing key in one locale is a
 * sentence in the wrong language on a screen somebody reads once, in a moment
 * that does not come again.
 *
 * ── THE PROPERTIES ──
 *
 * 1. Every locale carries every key, or names the gap in `messages/pending.json`
 *    — extracting a screen's hardcoded English and translating it are two
 *    different jobs, and the second needs a person this repository cannot hire.
 * 2. Every locale's version of a key takes the same placeholders. A translation
 *    that drops `{name}` is worse than a missing one: it renders a grammatical
 *    sentence with the person left out of it, on a product whose first rule
 *    (`PROMPTS.md` §5) is to render the recipient's name and never a pronoun.
 * 3. Neither of the two escape hatches above may rot. An allowlisted placeholder
 *    gap that no longer exists, and a pending key that has since been
 *    translated, are both failures — otherwise the first person to fix a string
 *    silently switches the gate off for it.
 */

import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
import test from 'node:test';

const SETTINGS = new URL('../../project.inlang/settings.json', import.meta.url);

interface Settings {
	baseLocale: string;
	locales: string[];
}

function settings(): Settings {
	return JSON.parse(readFileSync(SETTINGS, 'utf8')) as Settings;
}

/** A catalogue, minus the `$schema` key, which is tooling rather than copy. */
function catalogue(locale: string): Record<string, string> {
	const url = new URL(`../../messages/${locale}.json`, import.meta.url);
	const raw = JSON.parse(readFileSync(url, 'utf8')) as Record<string, unknown>;
	const out: Record<string, string> = {};
	for (const [key, value] of Object.entries(raw)) {
		if (key.startsWith('$')) continue;
		assert.equal(
			typeof value,
			'string',
			`${locale}.json: ${key} is ${typeof value}, and every message here is a plain string`
		);
		out[key] = value as string;
	}
	return out;
}

/** `{name}` and friends, in the order a reader meets them. Duplicates collapse. */
function placeholders(message: string): string[] {
	return [...new Set(message.match(/\{[a-zA-Z0-9_]+\}/g) ?? [])].sort();
}

/**
 * Keys that exist in the base locale and have not been translated yet, per
 * locale. Checked in at `web/messages/pending.json`.
 *
 * ── WHY THIS IS A FILE AND NOT A LOOSENED TEST ──
 *
 * Extracting a screen's hardcoded English into the catalogue and translating it
 * are two different jobs, and only the first is engineering. Without somewhere
 * to record the gap there are three bad options: hold the extraction until a
 * translator is free, ship machine-drafted copy into a product whose Hindi
 * already carries a "NOT REVIEWED BY A NATIVE SPEAKER" banner, or weaken the
 * gate for everything.
 *
 * So an untranslated key is declared, by name, in a file that shows up in a
 * diff. The list is a to-do with a test behind it: nothing may be listed that
 * is actually translated, and nothing may be missing that is not listed.
 */
const PENDING = new URL('../../messages/pending.json', import.meta.url);

function pending(): Record<string, string[]> {
	try {
		return JSON.parse(readFileSync(PENDING, 'utf8')) as Record<string, string[]>;
	} catch {
		return {};
	}
}

test('every locale carries every key, or declares it pending', () => {
	const { baseLocale, locales } = settings();
	const base = catalogue(baseLocale);
	const baseKeys = Object.keys(base).sort();
	const awaiting = pending();

	for (const locale of locales) {
		if (locale === baseLocale) continue;
		const other = catalogue(locale);
		const otherKeys = Object.keys(other).sort();
		const declared = new Set(awaiting[locale] ?? []);

		const missing = baseKeys.filter((k) => !(k in other) && !declared.has(k));
		const extra = otherKeys.filter((k) => !(k in base));

		assert.deepEqual(
			missing,
			[],
			`${locale}.json is missing ${missing.length} key(s) that ${baseLocale}.json has, and ` +
				`does not declare them in messages/pending.json. Paraglide will silently serve ` +
				`${baseLocale} for each one: ${missing.join(', ')}`
		);
		assert.deepEqual(
			extra,
			[],
			`${locale}.json has ${extra.length} key(s) ${baseLocale}.json does not. ` +
				`Either it is a stale translation of a deleted string, or ${baseLocale} is the one ` +
				`missing it: ${extra.join(', ')}`
		);
	}
});

/**
 * Placeholder gaps this gate found in copy that already shipped, held here so
 * the gate can be switched on without either weakening it or having a
 * non-native speaker rewrite Hindi.
 *
 * Each entry is a question for the native review `RELEASE.md` already gates on
 * — `values-hi/strings.xml` opens with "DRAFTED HINDI — NOT REVIEWED BY A
 * NATIVE SPEAKER. NOT RELEASE-READY", and `PROMPTS.md` §6 calls the anchors the
 * most carefully-worded strings in the product. **Delete the entry, do not add
 * to it**: a new string that drops a placeholder is the bug this test is for.
 */
const KNOWN_PLACEHOLDER_GAPS: ReadonlyMap<string, string> = new Map([
	/*
	 * Both entries are the same anchor, and both are a question for the native
	 * review rather than a verdict from this file.
	 *
	 * PROMPTS.md §6.1's technique for Hindi is to restructure a line so the verb
	 * agrees with an INANIMATE NOUN rather than with the person, and it names
	 * ख़ूबी as that noun for this specific anchor, exactly as it names साथ, पल
	 * and बात for the others. So hanging these two lines on the quality is the
	 * documented approach and is almost certainly why they read as they do.
	 *
	 * BUT §6.1 DOES NOT REQUIRE DROPPING THE NAME, and its own worked example
	 * keeps it: *"जब अनन्या ने आपका साथ दिया"* carries अनन्या while दिया agrees
	 * with साथ. Both things are true at once there. So "agree with the object"
	 * and §5's "always render the name" are not actually in conflict, and the
	 * open question for anchor 2 is narrower than it first looks: could these
	 * two lines keep the name and still hang agreement on ख़ूबी?
	 *
	 * A non-native speaker should not answer that, which is why these are
	 * allowlisted rather than rewritten. The reviewer also has to judge them as
	 * a PAIR — the field label above each does carry the name, and repeating it
	 * in consecutive Hindi lines may be what the drafter was avoiding. Delete an
	 * entry when it is settled.
	 */
	[
		'hi:prompt_unnoticed_strength_f1_hint',
		// en: "One time you saw {name} do it"
		// hi: "कोई एक मौक़ा जब आपने यह देखा"  ("One time you saw this")
		'§6.1 restructuring — यह refers back to ख़ूबी; native review to confirm'
	],
	[
		'hi:prompt_unnoticed_strength_f2_label',
		// en: "What {name} is good at"
		// hi: "वह ख़ूबी क्या है"  ("What that quality is")
		'§6.1 restructuring — the sentence hangs on ख़ूबी, the noun §6.1 names'
	]
]);

test('a translated string keeps every placeholder the original has', () => {
	const { baseLocale, locales } = settings();
	const base = catalogue(baseLocale);
	const found: string[] = [];

	for (const locale of locales) {
		if (locale === baseLocale) continue;
		const other = catalogue(locale);

		for (const [key, source] of Object.entries(base)) {
			const translated = other[key];
			if (translated === undefined) continue; // the test above owns that
			const want = placeholders(source);
			const got = placeholders(translated);
			if (want.join('|') === got.join('|')) continue;
			if (KNOWN_PLACEHOLDER_GAPS.has(`${locale}:${key}`)) continue;
			found.push(
				`${locale}.json: ${key} takes [${got.join(', ')}], ${baseLocale} takes [${want.join(', ')}]\n` +
					`    ${baseLocale}: ${source}\n    ${locale}: ${translated}`
			);
		}
	}

	assert.deepEqual(
		found,
		[],
		`A dropped {name} renders a sentence with the person left out of it, which is the ` +
			`one thing PROMPTS.md §5 does not allow:\n  ${found.join('\n  ')}`
	);
});

test('every known placeholder gap still exists, and is still a real gap', () => {
	/*
	 * The allowlist rots the moment somebody fixes one of these and forgets to
	 * delete the entry — after which the gate is quietly off for that string. So
	 * an entry that no longer describes a real mismatch is itself a failure.
	 */
	const { baseLocale, locales } = settings();
	const base = catalogue(baseLocale);
	const stale: string[] = [];

	for (const entry of KNOWN_PLACEHOLDER_GAPS.keys()) {
		const [locale, key] = entry.split(':');
		assert.ok(locales.includes(locale), `allowlist names unknown locale ${locale}`);
		const translated = catalogue(locale)[key];
		if (translated === undefined) continue; // the missing-key test owns it
		const same = placeholders(translated).join('|') === placeholders(base[key] ?? '').join('|');
		if (same) stale.push(entry);
	}

	assert.deepEqual(
		stale,
		[],
		`These allowlist entries no longer describe a mismatch — the string was fixed. ` +
			`Delete them, or the gate stays off for a string nobody is watching: ${stale.join(', ')}`
	);
});

test('no message is left empty or untranslated-by-copy in a non-base locale', () => {
	const { baseLocale, locales } = settings();
	const base = catalogue(baseLocale);

	for (const locale of locales) {
		if (locale === baseLocale) continue;
		const other = catalogue(locale);
		const blank = Object.entries(other)
			.filter(([, v]) => v.trim().length === 0)
			.map(([k]) => k);
		assert.deepEqual(blank, [], `${locale}.json has empty message(s): ${blank.join(', ')}`);

		/*
		 * A string identical to the base locale's is usually a placeholder
		 * somebody meant to come back to. It is legitimate for a few — a brand
		 * name, a bare URL, a number — so this reports rather than fails, and the
		 * assertion below only catches the case where it is nearly everything,
		 * which means the catalogue was copied and never translated.
		 */
		const identical = Object.keys(base).filter((k) => other[k] === base[k]);
		const ratio = identical.length / Object.keys(base).length;
		assert.ok(
			ratio < 0.5,
			`${locale}.json is ${Math.round(ratio * 100)}% identical to ${baseLocale}.json ` +
				`(${identical.length} of ${Object.keys(base).length} strings). That is a copied ` +
				`catalogue, not a translated one.`
		);
	}
});

test('nothing declared pending has quietly been translated', () => {
	/*
	 * The list rots the same way the placeholder allowlist does: somebody
	 * translates a string, forgets to remove its name here, and the key is then
	 * exempt from the missing-key check forever. An entry that is no longer
	 * missing is a failure, so draining the list is enforced rather than hoped
	 * for.
	 */
	const { baseLocale, locales } = settings();
	const base = catalogue(baseLocale);
	const awaiting = pending();

	for (const [locale, keys] of Object.entries(awaiting)) {
		assert.ok(
			locales.includes(locale),
			`messages/pending.json names locale "${locale}", which is not in settings.json`
		);
		const other = catalogue(locale);

		const done = keys.filter((k) => k in other);
		assert.deepEqual(
			done,
			[],
			`These are translated in ${locale}.json but still listed in messages/pending.json. ` +
				`Remove them, or they stay exempt from the missing-key check: ${done.join(', ')}`
		);

		const unknown = keys.filter((k) => !(k in base));
		assert.deepEqual(
			unknown,
			[],
			`messages/pending.json lists key(s) that ${baseLocale}.json does not have — either ` +
				`a typo or a string that was deleted: ${unknown.join(', ')}`
		);
	}
});

test('the pending list is visible, and reported', () => {
	/*
	 * Not an assertion about size — a growing list is a legitimate state while a
	 * surface is being extracted ahead of translation. It prints, so the number
	 * is in the CI log rather than only in a file nobody opens.
	 */
	const { baseLocale, locales } = settings();
	const total = Object.keys(catalogue(baseLocale)).length;
	const awaiting = pending();
	for (const locale of locales) {
		if (locale === baseLocale) continue;
		const n = (awaiting[locale] ?? []).length;
		const pct = Math.round(((total - n) / total) * 100);
		console.log(`    ${locale}: ${total - n}/${total} translated (${pct}%), ${n} pending`);
	}
	assert.ok(true);
});
