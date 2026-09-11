/**
 * Run:  node --import ./tools/web-test-loader.mjs --test 'web/src/**\/*.test.mts'
 *
 * `item.body_lang` is written once and, after `TECH.md` §6's reseal, can never
 * be corrected. These are the cases that decide it.
 *
 * THE TEST THAT MATTERS is "Devanagari never resolves to en" — that single
 * regression is what put `bodyLang: getLocale()` in the codebase, and it is
 * silent: the message arrives, reads fine in the organizer's browser, and only
 * the recipient's own vault shows Hindi at Latin metrics, months later.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { bodyLangFrom, dominantScript, indicScriptOfField } from './bodyLang.ts';

/* ── the script that was typed decides ──────────────────────────────────── */

test('Devanagari never resolves to en, whatever the UI locale says', () => {
	const hindi = 'आप चार घंटे गाड़ी चलाकर आए और मेरे पास चुपचाप बैठे रहे।';
	assert.equal(bodyLangFrom([hindi, ''], 'en'), 'hi');
	assert.equal(dominantScript(hindi), 'hi');
});

test('Gurmukhi resolves to pa and Tamil to ta', () => {
	assert.equal(bodyLangFrom(['ਤੁਸੀਂ ਮੇਰੇ ਨਾਲ ਬੈਠੇ ਰਹੇ।', ''], 'en'), 'pa');
	assert.equal(bodyLangFrom(['நீங்கள் என்னுடன் அமர்ந்திருந்தீர்கள்.', ''], 'en'), 'ta');
});

test('Devanagari vowel signs and the danda count as Devanagari', () => {
	// Marks, not base letters: a Hindi sentence is mostly these by volume.
	assert.equal(dominantScript('कीऔंः।'), 'hi');
});

/* ── Hinglish in Latin script is en, and that is the correct answer ─────── */

test('Latin-script Hindi stays on the UI locale, not on hi', () => {
	assert.equal(bodyLangFrom(['Aap ne mujhe bahut sambhala us din.', ''], 'en'), 'en');
	assert.equal(indicScriptOfField('Aap ne mujhe bahut sambhala'), null);
});

test('an English message with one Devanagari word in it is still Devanagari-faced', () => {
	// Plurality over the field, and the Indic side wins a tie: a Latin face
	// breaks mid-word on the cluster, a Devanagari face does not.
	assert.equal(dominantScript('Nani कहती थीं कि जल्दी आ जाओ'), 'hi');
	assert.equal(dominantScript('We drove to Pune with Nani and ate there'), 'latin');
});

/* ── the fallback, and only as a fallback ──────────────────────────────── */

test('the UI locale is used only when nothing in the message says otherwise', () => {
	assert.equal(bodyLangFrom(['Thank you for everything.', ''], 'hi'), 'hi');
	assert.equal(bodyLangFrom(['', ''], 'en'), 'en');
	assert.equal(bodyLangFrom([], ''), 'en');
});

test('digits, emoji and punctuation are not evidence of a language', () => {
	assert.equal(dominantScript('14/03 — 🎂🎉 !!!'), null);
	assert.equal(bodyLangFrom(['14/03 — 🎂', ''], 'en'), 'en');
});

/* ── field order ───────────────────────────────────────────────────────── */

test('the first field that is in an Indic script decides', () => {
	// Field 1 is the fact and is never empty, so it leads…
	assert.equal(bodyLangFrom(['वह दिन मुझे याद है', 'It mattered a lot.'], 'en'), 'hi');
	// …but a contributor who breaks into Devanagari for what it meant has still
	// written something that needs the Devanagari face.
	assert.equal(bodyLangFrom(['You drove four hours.', 'वही सही था।'], 'en'), 'hi');
});
