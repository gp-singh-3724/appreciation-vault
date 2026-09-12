/**
 * The web routes a message to the same face Android does.
 *
 * Android's `MessageTokenScriptTest` pins `Primitives.kt:messageToken`. This is
 * the other half: the same language lists, checked against the Kotlin by
 * reading it, so the two cannot drift silently. They already had — the web's
 * inline Devanagari list carried `doi` and `brx` and was missing `bho`, which
 * meant a Bhojpuri message picked up the bundled Devanagari face on a phone and
 * the Latin one in the browser.
 */

import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
import test from 'node:test';

import { messageScript } from './script.ts';

const PRIMITIVES = new URL(
	'../../../androidApp/src/main/kotlin/com/example/vault/android/ui/support/Primitives.kt',
	import.meta.url
);

/** `private val NAME_LANGUAGES = setOf("a", "b")` → `['a','b']`. */
function kotlinSet(source: string, name: string): string[] {
	const match = source.match(new RegExp(`${name}\\s*=\\s*setOf\\(([^)]*)\\)`));
	assert.ok(match, `${name} not found in Primitives.kt`);
	return [...(match[1]?.matchAll(/"([^"]+)"/g) ?? [])].map((m) => m[1] as string).sort();
}

test('the language lists are the ones Android routes on', () => {
	const kt = readFileSync(PRIMITIVES, 'utf8');

	for (const [name, script] of [
		['DEVANAGARI_LANGUAGES', 'indic'],
		['GURMUKHI_LANGUAGES', 'gurmukhi'],
		['TAMIL_LANGUAGES', 'tamil']
	] as const) {
		for (const lang of kotlinSet(kt, name)) {
			assert.equal(
				messageScript(lang),
				script,
				`Android routes "${lang}" to ${script}; the web does not. The two lists have ` +
					`drifted, and the same message now renders in different faces on the two ` +
					`platforms.`
			);
		}
	}
});

test('a region subtag does not change the face', () => {
	assert.equal(messageScript('hi-IN'), 'indic');
	assert.equal(messageScript('ta-LK'), 'tamil');
	assert.equal(messageScript('PA-in'), 'gurmukhi');
});

test('Latin is the default, and an unknown script renders rather than throwing', () => {
	for (const lang of ['en', 'en-GB', 'fr', 'zz', '', null, undefined]) {
		assert.equal(messageScript(lang), 'latin', `${String(lang)} should fall to latin`);
	}
});

test('Shahmukhi Punjabi is not claimed', () => {
	/*
	 * `pnb` is Western Punjabi, normally written in Shahmukhi, for which this
	 * product bundles no face. Android excludes it deliberately and so does this.
	 * `pa-Arab` still routes to Gurmukhi and renders wrongly — a known limitation
	 * inherited from Android, fixable only at the contributor's language picker.
	 */
	assert.equal(messageScript('pnb'), 'latin');
});
