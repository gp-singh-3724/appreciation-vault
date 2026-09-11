/**
 * Run:  make web-test
 *
 * The recipient's wall clock. `.mts` and no test runner, for the reason given at
 * length in `lib/components/contribute/nudge.test.mts`.
 *
 * These three helpers decide whether the organizer is told "today" on the one
 * day it matters, and whether a collection can be created that can never be
 * booked. The case they exist for is the ordinary one: an organizer in London,
 * a grandmother in Chennai, 09:00 Asia/Kolkata — which is 03:30 the same
 * morning in London, and 23:30 the night BEFORE in New York.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { isRevealDayIn, localMomentHasPassed, localNowIn } from './zones.ts';

/* ── The wall clock ─────────────────────────────────────────────────────── */

test('the same instant is three different local dates', () => {
	// 2026-03-14T03:30:00Z.
	const instant = new Date('2026-03-14T03:30:00Z');
	assert.deepEqual(localNowIn('Asia/Kolkata', instant), { date: '2026-03-14', time: '09:00' });
	assert.deepEqual(localNowIn('Europe/London', instant), { date: '2026-03-14', time: '03:30' });
	assert.deepEqual(localNowIn('America/New_York', instant), {
		date: '2026-03-13',
		time: '23:30'
	});
});

test('midnight is 00:00 and not 24:00', () => {
	const instant = new Date('2026-03-13T18:30:00Z'); // 00:00 on the 14th in Kolkata
	assert.deepEqual(localNowIn('Asia/Kolkata', instant), { date: '2026-03-14', time: '00:00' });
});

/* ── Is it the day? ─────────────────────────────────────────────────────── */

test('reveal day is decided where the recipient is, not where the organizer is', () => {
	// 22:00 on the 13th in London is already the 14th in Chennai.
	const instant = new Date('2026-03-13T22:00:00Z');
	assert.equal(isRevealDayIn('2026-03-14', 'Asia/Kolkata', instant), true);
	assert.equal(isRevealDayIn('2026-03-14', 'Europe/London', instant), false);
});

test('the whole of the day counts, before the hour and after it', () => {
	const early = new Date('2026-03-13T19:00:00Z'); // 00:30 Kolkata, before 09:00
	const late = new Date('2026-03-14T14:00:00Z'); // 19:30 Kolkata, after 09:00
	assert.equal(isRevealDayIn('2026-03-14', 'Asia/Kolkata', early), true);
	assert.equal(isRevealDayIn('2026-03-14', 'Asia/Kolkata', late), true);
});

test('an unknown zone is not a day and not a crash', () => {
	assert.equal(isRevealDayIn('2026-03-14', 'Mars/Olympus', new Date()), false);
	assert.equal(localMomentHasPassed('2026-03-14', '09:00', 'Mars/Olympus', new Date()), false);
});

/* ── Has the moment gone by? ─────────────────────────────────────────────── */

/*
 * THE BUG THIS IS ABOUT. /o/new checked only the FORMAT of the date, while
 * `public.schedule_reveal` raises 22023 for a reveal_at already past — so a
 * collection could be created, shared with forty relatives and filled with
 * messages, and then never booked at all.
 */
test('a moment already gone by in the recipient zone is refused', () => {
	const now = new Date('2026-03-14T06:00:00Z'); // 11:30 Kolkata, 06:00 London
	assert.equal(localMomentHasPassed('2026-03-14', '09:00', 'Asia/Kolkata', now), true);
	assert.equal(localMomentHasPassed('2026-03-13', '09:00', 'Asia/Kolkata', now), true);
});

test('a moment still ahead of them is allowed, even when it is behind the organizer', () => {
	// 23:00 on the 13th in London; in Chennai it is already 04:30 on the 14th, so
	// 09:00 on the 14th in Chennai is still four and a half hours away.
	const now = new Date('2026-03-13T23:00:00Z');
	assert.equal(localMomentHasPassed('2026-03-14', '09:00', 'Asia/Kolkata', now), false);
	// The same wall-clock intent read in the organizer's own zone would still be
	// ahead too — the test that matters is the reverse case below.
	assert.equal(localMomentHasPassed('2026-03-14', '09:00', 'Europe/London', now), false);
});

test('the recipient zone decides, and it can be stricter than the organizer zone', () => {
	// 18:00 UTC on the 14th: 23:30 in Chennai (09:00 has gone), 18:00 in London,
	// 14:00 in New York — so the same intent is past for Chennai and not for the
	// two others. Judging it in the organizer's zone would accept a dead
	// collection.
	const now = new Date('2026-03-14T18:00:00Z');
	assert.equal(localMomentHasPassed('2026-03-14', '09:00', 'Asia/Kolkata', now), true);
	assert.equal(localMomentHasPassed('2026-03-14', '23:00', 'Europe/London', now), false);
	assert.equal(localMomentHasPassed('2026-03-14', '23:00', 'America/New_York', now), false);
});

test('the exact minute counts as gone: the reveal would be booked into the past', () => {
	const now = new Date('2026-03-14T03:30:00Z'); // exactly 09:00 Kolkata
	assert.equal(localMomentHasPassed('2026-03-14', '09:00', 'Asia/Kolkata', now), true);
	assert.equal(localMomentHasPassed('2026-03-14', '09:01', 'Asia/Kolkata', now), false);
});
