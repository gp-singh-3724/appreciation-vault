/**
 * Run:  cd web && node --test 'src/lib/components/contribute/*.test.mts'
 *
 * Node 26's built-in runner, strip-types, no test framework. `web/` has no test
 * dependency and this file deliberately does not add one — `nudge.ts` and
 * `draft.ts` are import-free precisely so that the rule they protect can be
 * checked with nothing but the runtime that is already installed.
 *
 * `.mts`, NOT `.ts`, AND THAT IS THE ONLY REASON. Node's ESM resolver requires
 * the real `./nudge.ts` specifier, while `tsconfig.json` does not set
 * `allowImportingTsExtensions`, so `svelte-check` rejects exactly that
 * specifier. The generated `.svelte-kit/tsconfig.json` includes a `.ts` glob
 * under `src` and therefore does not match `.mts`, which resolves the standoff
 * without touching a file this milestone does not own. When a runner is added
 * to `web/package.json`, this becomes an ordinary `.test.ts` and the extensions
 * come off the imports.
 *
 * THE TEST THAT MATTERS is "a nudge never blocks submit" at the bottom. Every
 * other case in this file exists to make sure the nudge actually fires, because
 * a nudge that never fires would pass that test trivially.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { nudgeFor, countWords, NUDGE_MIN_WORDS } from './nudge.ts';
import { canSubmit, emptyDraft, loadDraft, saveDraft, clearDraft, draftKey } from './draft.ts';
import type { DraftStore } from './draft.ts';

const EN = 'en';

function draft(whatHappened: string, whyItMattered = '') {
	return { ...emptyDraft(), promptId: 'anchor.showed_up', whatHappened, whyItMattered };
}

/* ── PROMPTS.md §4 rule 1: field 1 under about eight words ──────────────── */

test('rule 1 fires on a short first field', () => {
	assert.equal(nudgeFor({ whatHappened: 'She was there.', whyItMattered: '', locale: EN }), 'more_detail');
});

test('rule 1 stays quiet once the first field carries an event', () => {
	assert.equal(
		nudgeFor({
			whatHappened: 'When my dad was in hospital you drove four hours and sat with me.',
			whyItMattered: 'You did not say anything, and that was the right thing.',
			locale: EN
		}),
		null
	);
});

test('rule 1 is a threshold on the FIRST field only', () => {
	// PROMPTS.md §4: the second field carries significance, not the event.
	const long = 'one two three four five six seven eight nine ten';
	assert.equal(countWords(long), 10);
	assert.equal(nudgeFor({ whatHappened: 'Short.', whyItMattered: long, locale: EN }), 'more_detail');
	assert.ok(countWords('Short.') < NUDGE_MIN_WORDS);
});

test('an untouched form is not nudged', () => {
	assert.equal(nudgeFor({ whatHappened: '', whyItMattered: '', locale: EN }), null);
});

/* ── PROMPTS.md §4 rule 2: only trait words, with nothing else ──────────── */

test('rule 2 fires on adjectives with nothing under them', () => {
	assert.equal(
		nudgeFor({ whatHappened: 'She is so kind', whyItMattered: 'and very caring', locale: EN }),
		'one_time'
	);
});

test('rule 2 does NOT fire when a real noun survives the filler strip', () => {
	// PROMPTS.md §1.1's own broken-prompt example. It is short, so it earns the
	// length question — but not the trait-only one, because "listener" is an
	// actual thing she did.
	assert.equal(
		nudgeFor({ whatHappened: "She's a good listener", whyItMattered: '', locale: EN }),
		'more_detail'
	);
});

test('rule 2 wins over rule 1 when both match', () => {
	// A trait-only message is always also a short one. Asking for a length is
	// the wrong question; asking for one occasion is the right one.
	assert.equal(nudgeFor({ whatHappened: 'Amazing', whyItMattered: '', locale: EN }), 'one_time');
});

test('an eleven-word message with an event in it is left alone', () => {
	// PROMPTS.md §4: "'You said "just come." So I came.' is eleven words and is
	// better than most long entries."
	assert.equal(
		nudgeFor({
			whatHappened: 'You said "just come." So I came, that same night, alone.',
			whyItMattered: '',
			locale: EN
		}),
		null
	);
});

test('Devanagari is tokenised, not treated as one word', () => {
	assert.equal(countWords('जब आपने मेरा साथ दिया'), 5);
	assert.equal(
		nudgeFor({ whatHappened: 'जब आपने मेरा साथ दिया', whyItMattered: '', locale: 'hi' }),
		'more_detail'
	);
});

test('an unknown locale falls back to the English lists rather than to silence', () => {
	assert.equal(nudgeFor({ whatHappened: 'Kind and sweet', whyItMattered: '', locale: 'ta' }), 'one_time');
});

/* ══════════════════════════════════════════════════════════════════════════
 * THE NON-NEGOTIABLE. PROMPTS.md §4: "Both are nudges. Neither blocks
 * submission, ever." / "A generic message is worth more than no message."
 * ══════════════════════════════════════════════════════════════════════════ */

test('submit works while the more_detail nudge is showing', () => {
	const d = draft('She was there.');
	assert.equal(nudgeFor({ ...d, locale: EN }), 'more_detail', 'precondition: the nudge is showing');
	assert.equal(canSubmit(d), true, 'PROMPTS.md §4 — a nudge must never block submit');
});

test('submit works while the one_time nudge is showing', () => {
	const d = draft('Kind', 'and sweet');
	assert.equal(nudgeFor({ ...d, locale: EN }), 'one_time', 'precondition: the nudge is showing');
	assert.equal(canSubmit(d), true, 'PROMPTS.md §4 — a nudge must never block submit');
});

test('submit works with the nudge showing AND dismissed AND unanswered', () => {
	// The full state a real contributor lands in: nudged, waved it away, sent
	// the generic message anyway. Every one of these must be sendable.
	for (const settled of [false, true]) {
		const d = { ...draft('Amazing'), nudgeShown: 'one_time' as const, nudgeSettled: settled };
		assert.equal(canSubmit(d), true);
	}
});

test('the second field is never required', () => {
	// It carries the meaning, but an event alone is still a fact the reader
	// cannot argue with (PROMPTS.md §1). Requiring it would be a block.
	assert.equal(canSubmit(draft('When my father died you came and cleared the kitchen.')), true);
});

test('the only thing that blocks submit is an empty first field and no anchor', () => {
	assert.equal(canSubmit(draft('')), false);
	assert.equal(canSubmit(draft('   \n  ')), false);
	assert.equal(canSubmit({ ...emptyDraft(), promptId: null, whatHappened: 'Something real.' }), false);
});

/* ── drafts survive a flaky connection (TECH.md §5, STRATEGY.md §4) ─────── */

function memoryStore(): DraftStore & { map: Map<string, string> } {
	const map = new Map<string, string>();
	return {
		map,
		getItem: (k) => map.get(k) ?? null,
		setItem: (k, v) => void map.set(k, v),
		removeItem: (k) => void map.delete(k)
	};
}

test('a draft round-trips, and clearing removes it', () => {
	const store = memoryStore();
	const d = { ...draft('We sat on the steps until it got dark.', 'I still think about it.'), authorName: 'Rohan' };
	saveDraft(store, 'tok', d);
	assert.deepEqual(loadDraft(store, 'tok'), d);
	clearDraft(store, 'tok');
	assert.deepEqual(loadDraft(store, 'tok'), emptyDraft());
});

test('the storage key never contains the link secret', () => {
	// TECH.md §6 — the token is a capability. It is already in the URL; it does
	// not also need to outlive the tab in localStorage.
	const token = 'S3CRET-link-token-value';
	assert.equal(draftKey(token).includes(token), false);
	assert.notEqual(draftKey(token), draftKey(`${token}x`));
});

test('a corrupt or stale stored draft degrades to an empty one, never throws', () => {
	const store = memoryStore();
	for (const junk of ['', 'not json', '[]', 'null', '{"v":999,"whatHappened":"x"}']) {
		store.map.set(draftKey('tok'), junk);
		assert.deepEqual(loadDraft(store, 'tok'), emptyDraft());
	}
});

test('storage that throws is survivable', () => {
	const hostile: DraftStore = {
		getItem: () => {
			throw new Error('SecurityError');
		},
		setItem: () => {
			throw new Error('QuotaExceededError');
		},
		removeItem: () => {
			throw new Error('SecurityError');
		}
	};
	assert.deepEqual(loadDraft(hostile, 'tok'), emptyDraft());
	assert.doesNotThrow(() => saveDraft(hostile, 'tok', emptyDraft()));
	assert.doesNotThrow(() => clearDraft(hostile, 'tok'));
	assert.deepEqual(loadDraft(null, 'tok'), emptyDraft());
});
