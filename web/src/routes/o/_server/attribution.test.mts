/**
 * Run:  make web-test
 *
 * Who wrote, said once each. The failure this prevents is small on screen and
 * bad in the moment: the organizer is told who loves this person, and the
 * product says "Priya, Priya and Arjun have written for Ananya" because
 * `submit_contribution` minted two person rows for one aunt (0008 §2, on
 * purpose — the alternative is an impersonation primitive).
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { attribution } from './attribution.ts';

test('one aunt writing twice is one name', () => {
	const result = attribution([
		{ authorName: 'Priya' },
		{ authorName: 'Priya' },
		{ authorName: 'Arjun' }
	]);
	assert.deepEqual(result.names, ['Priya', 'Arjun']);
	assert.equal(result.unnamed, 0);
});

test('first spelling wins, and case or spacing is not a second person', () => {
	const result = attribution([
		{ authorName: 'Priya Sharma' },
		{ authorName: 'priya  sharma' },
		{ authorName: ' PRIYA SHARMA ' }
	]);
	assert.deepEqual(result.names, ['Priya Sharma']);
});

test('order is the order they wrote in', () => {
	const result = attribution([
		{ authorName: 'Meera' },
		{ authorName: 'Arjun' },
		{ authorName: 'Meera' },
		{ authorName: 'Kabir' }
	]);
	assert.deepEqual(result.names, ['Meera', 'Arjun', 'Kabir']);
});

/*
 * An undisclosed author has no name to compare, so these are counted and never
 * collapsed. Expected to be zero wherever 0011 is applied; the surfaces still
 * read correctly where it is not.
 */
test('messages with no disclosed author are counted, not named', () => {
	const result = attribution([
		{ authorName: null },
		{ authorName: null },
		{ authorName: '   ' },
		{ authorName: 'Priya' }
	]);
	assert.deepEqual(result.names, ['Priya']);
	assert.equal(result.unnamed, 3);
});

test('nothing written is no names and nothing to say', () => {
	const result = attribution([]);
	assert.deepEqual(result.names, []);
	assert.equal(result.unnamed, 0);
});
