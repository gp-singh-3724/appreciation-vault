/**
 * Run:  make web-test
 *
 * The organizer's calendar entry. Two things are tested here and the second one
 * is the one that matters: that the file is a calendar a client will accept, and
 * that it NAMES NOBODY. A calendar entry is read off a lock screen, and in the
 * families this product is for the phone gets passed around — if this file ever
 * carries the recipient's name, the surprise is over and the product did it.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { revealReminderCalendar } from './ics.ts';

const INPUT = {
	collectionId: 'cccccccc-0000-0000-0000-00000000c001',
	revealAt: '2026-03-14T03:30:00+00:00',
	collectionUrl: 'https://example.test/o/c/cccccccc-0000-0000-0000-00000000c001',
	stampedAt: new Date('2026-02-01T10:00:00Z')
};

function body(): string {
	const out = revealReminderCalendar(INPUT);
	assert.ok(out, 'expected a calendar');
	return out;
}

test('it is a calendar, with one event, at the reveal instant in UTC', () => {
	const out = body();
	assert.match(out, /^BEGIN:VCALENDAR\r\n/);
	assert.match(out, /\r\nEND:VCALENDAR\r\n$/);
	assert.match(out, /\r\nDTSTART:20260314T033000Z\r\n/);
	assert.match(out, /\r\nDTEND:20260314T034500Z\r\n/);
	assert.match(out, /\r\nDTSTAMP:20260201T100000Z\r\n/);
	assert.equal(out.split('BEGIN:VEVENT').length - 1, 1);
});

test('the uid is stable for the collection, so re-downloading updates the entry', () => {
	const first = body();
	const second = revealReminderCalendar({ ...INPUT, stampedAt: new Date('2026-03-01T10:00:00Z') });
	const uid = /UID:[^\r]+/.exec(first)?.[0];
	assert.ok(uid);
	assert.ok(second?.includes(uid));
});

test('two alarms: the day before, which has slack, and the moment itself', () => {
	const out = body();
	assert.equal(out.split('BEGIN:VALARM').length - 1, 2);
	assert.match(out, /\r\nTRIGGER:-P1D\r\n/);
	assert.match(out, /\r\nTRIGGER:-PT0M\r\n/);
});

/* THE TEST THAT MATTERS. */
test('it names nobody and counts nothing', () => {
	const out = revealReminderCalendar({
		...INPUT,
		// Whatever is passed in, only the id and the url may appear.
		collectionUrl: 'https://example.test/o/c/cccccccc-0000-0000-0000-00000000c001'
	});
	assert.ok(out);
	assert.doesNotMatch(out, /Ananya|Priya|grandmother/i);
	// No digit anywhere except the timestamps, the trigger and the ids.
	const prose = out
		.split('\r\n')
		.filter((line) => line.startsWith('SUMMARY:') || line.startsWith('DESCRIPTION:'))
		.join(' ');
	assert.doesNotMatch(prose, /\d/);
});

test('commas and semicolons are escaped rather than ending the property', () => {
	const out = body();
	// The summary carries an em dash and a comma-free clause today; the escape
	// itself is what is being checked, so a comma is forced through a url.
	const escaped = revealReminderCalendar({
		...INPUT,
		collectionUrl: 'https://example.test/o/c/a,b;c'
	});
	assert.ok(escaped);
	assert.match(escaped, /URL:https:\/\/example\.test\/o\/c\/a\\,b\\;c/);
	assert.ok(!out.includes('\n\n'));
});

test('no content line exceeds the 75-octet limit', () => {
	for (const line of body().split('\r\n')) {
		assert.ok(
			Buffer.byteLength(line, 'utf8') <= 75,
			`line too long for RFC 5545: ${line.slice(0, 40)}…`
		);
	}
});

test('a collection with no usable instant produces nothing rather than a broken file', () => {
	assert.equal(revealReminderCalendar({ ...INPUT, revealAt: 'not a date' }), null);
});
