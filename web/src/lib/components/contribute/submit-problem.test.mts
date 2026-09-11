/**
 * Run:  make web-test
 *
 * The send button's refusal says the true thing. The regression: with no anchor
 * chosen there are no boxes on the screen, and "write something in the first
 * box" named a box that did not exist. The two states are distinct here so the
 * page cannot conflate them again.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { canSubmit, emptyDraft, submitProblem } from './draft.ts';

test('no anchor chosen is its own problem, whatever is in the boxes', () => {
	assert.equal(submitProblem(emptyDraft()), 'anchor');
	assert.equal(submitProblem({ ...emptyDraft(), whatHappened: 'something true' }), 'anchor');
});

test('an anchor chosen and a blank first box is the empty problem', () => {
	assert.equal(submitProblem({ ...emptyDraft(), promptId: 'anchor.showed_up' }), 'empty');
	assert.equal(
		submitProblem({ ...emptyDraft(), promptId: 'anchor.showed_up', whatHappened: '   \n' }),
		'empty'
	);
});

test('an anchor and a first box is sendable — the second box is never required', () => {
	const draft = { ...emptyDraft(), promptId: 'anchor.showed_up', whatHappened: 'You came.' };
	assert.equal(submitProblem(draft), null);
	assert.equal(canSubmit(draft), true);
	assert.equal(canSubmit({ ...draft, whyItMattered: '' }), true);
});

test('canSubmit and submitProblem cannot disagree', () => {
	for (const draft of [
		emptyDraft(),
		{ ...emptyDraft(), promptId: 'anchor.said' },
		{ ...emptyDraft(), promptId: 'anchor.said', whatHappened: 'x' },
		{ ...emptyDraft(), whatHappened: 'x' }
	]) {
		assert.equal(canSubmit(draft), submitProblem(draft) === null);
	}
});
