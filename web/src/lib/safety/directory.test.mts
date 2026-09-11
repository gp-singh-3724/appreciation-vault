/**
 * Run:  make web-test      (node --import ./tools/web-test-loader.mjs --test 'web/src/**' + '/*.test.mts')
 *
 * Node's built-in runner, no test framework — see the header of
 * `web/src/lib/components/contribute/nudge.test.mts` for why `web/` has no test dependency and
 * why these files are `.mts`.
 *
 * ── WHAT THIS FILE IS REALLY FOR ──
 *
 * `crisis-directory.generated.ts` is emitted from
 * `shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt`, and
 * `CrisisDirectoryEmitTest` on the Kotlin side already fails the build if the committed file is
 * not exactly what the Kotlin emits. That check needs a JDK.
 *
 * This one does not. A person working only in `web/` — no Gradle, no Android SDK — can still edit
 * the Kotlin (it is a plain list) or hand-edit the generated TypeScript, and "the web copy of the
 * crisis numbers quietly stopped matching the verified list" is the exact failure the whole
 * single-source arrangement exists to prevent. So this reads both files as text and insists they
 * describe the same directory.
 *
 * It also pins the semantics the Android screen is careful about: dialer-not-dial, new tab not
 * WebView, authored order, worldwide directories reachable from every region, nothing counted.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import {
	CRISIS_LISTINGS,
	CRISIS_REGIONS,
	CRISIS_TIME_ZONES,
	CRISIS_TIME_ZONE_PREFIXES,
	CRISIS_WITHHELD_IDS
} from './crisis-directory.generated.ts';
import {
	currentTimeZone,
	hrefFor,
	isCrisisRegion,
	listingFor,
	opensInNewTab,
	reachFor,
	regionForTimeZone
} from './region.ts';
import { crisisRowLine } from './copy.ts';

const here = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(here, '..', '..', '..', '..');
const kotlinPath = resolve(
	repoRoot,
	'shared/src/commonMain/kotlin/com/example/vault/shared/safety/CrisisDirectory.kt'
);
const kotlin = readFileSync(kotlinPath, 'utf8');

const shipped = Object.values(CRISIS_LISTINGS).flatMap((listing) => listing.resources);
const shippedIds = [...new Set(shipped.map((resource) => resource.id))];

/* ── the two files describe the same directory ───────────────────────────── */

test('every row in the Kotlin is either shipped here or listed as withheld', () => {
	const inKotlin = [...kotlin.matchAll(/\bid = "([a-z0-9-]+)"/g)].map((match) => match[1]);
	assert.ok(inKotlin.length > 0, 'found no resource ids in the Kotlin — has the file moved?');
	assert.deepEqual(
		[...inKotlin].sort(),
		[...shippedIds, ...CRISIS_WITHHELD_IDS].sort(),
		'the Kotlin directory and the generated TypeScript disagree about which rows exist. ' +
			'Regenerate with AV_CRISIS_EMIT=1 ./gradlew :shared:allTests and commit the result — ' +
			'never hand-edit the generated file.'
	);
});

test('no withheld row reaches a screen', () => {
	for (const id of CRISIS_WITHHELD_IDS) {
		assert.ok(
			!shippedIds.includes(id),
			`${id} is withheld in the Kotlin and shipped here anyway`
		);
	}
});

test('every number, short code and url shipped here is in the Kotlin verbatim', () => {
	for (const resource of shipped) {
		const contact = resource.contact;
		const value =
			contact.kind === 'web' ? contact.url : contact.number;
		assert.ok(
			kotlin.includes(`"${value}"`),
			`${resource.id} ships ${value}, which is not in the Kotlin. These are phone numbers ` +
				`someone may dial tonight; the two files are not allowed to disagree.`
		);
		if (contact.kind === 'sms') {
			assert.ok(
				kotlin.includes(`keyword = "${contact.keyword}"`),
				`${resource.id} ships the keyword ${contact.keyword}, which is not in the Kotlin`
			);
		}
		assert.ok(
			kotlin.includes(`availability = "${resource.availability}"`),
			`${resource.id} ships the hours "${resource.availability}", which are not in the Kotlin`
		);
	}
});

/* ── the shape of what is shown ──────────────────────────────────────────── */

test('no region is ever empty', () => {
	for (const region of CRISIS_REGIONS) {
		assert.ok(listingFor(region).resources.length > 0, `${region} would render nothing`);
	}
});

test('the worldwide directories are reachable from every region, and come last', () => {
	for (const region of CRISIS_REGIONS) {
		const ids = listingFor(region).resources.map((resource) => resource.id);
		assert.deepEqual(
			ids.slice(-2),
			['find-a-helpline', 'befrienders-worldwide'],
			`${region} does not end with the worldwide directories, in authored order`
		);
	}
});

test('every region has an emergency number for its closing sentence', () => {
	for (const region of CRISIS_REGIONS) {
		assert.match(listingFor(region).emergencyNumber, /^[0-9]{3}$/);
	}
});

test('a tapped link is always https, and a dialled number is dialable', () => {
	for (const resource of shipped) {
		const contact = resource.contact;
		if (contact.kind === 'web') assert.ok(contact.url.startsWith('https://'), contact.url);
		if (contact.kind === 'phone') assert.match(contact.number, /^\+?[0-9]+$/);
		if (contact.kind === 'sms') assert.match(contact.number, /^[0-9]+$/);
	}
});

test('nothing counts anything (DESIGN.md §13)', () => {
	for (const resource of shipped) {
		assert.doesNotMatch(
			`${resource.name} ${resource.description} ${resource.availability}`,
			/\b\d+\s+(helplines?|resources?|options?|lines?|languages?)\b/i,
			`${resource.id} counts something`
		);
	}
});

/* ── the Android semantics, preserved ────────────────────────────────────── */

test('a phone row hands the number to the dialer and stops there', () => {
	assert.equal(hrefFor({ kind: 'phone', number: '+912227546669' }), 'tel:+912227546669');
	assert.equal(opensInNewTab({ kind: 'phone', number: '988' }), false);
});

test('a text row prefills the keyword in the form iOS also accepts', () => {
	assert.equal(hrefFor({ kind: 'sms', number: '741741', keyword: 'HOME' }), 'sms:741741?&body=HOME');
	assert.equal(opensInNewTab({ kind: 'sms', number: '741741', keyword: 'HOME' }), false);
});

test('a directory row opens in a new tab, never in a frame', () => {
	assert.equal(hrefFor({ kind: 'web', url: 'https://findahelpline.com' }), 'https://findahelpline.com');
	assert.equal(opensInNewTab({ kind: 'web', url: 'https://findahelpline.com' }), true);
});

/*
 * The digits are on the screen, not only in the href.
 *
 * Half the recipients this block exists for are reading it on a device where `tel:` and `sms:`
 * do nothing — a desktop, a Mac, an iPad, a work laptop, all ordinary ways to open a link out of
 * a months-old chat. A row that carries the number only inside its href is, there, a bordered box
 * that does nothing with no number to write down, and a screen reader hears "Call · Day and
 * night" and never the number at all. Android's `CrisisResourcesScreen.CrisisRow` renders
 * `"$verb $reach · ${availability}"` as visible text; these pin the same thing on this side.
 */

test('a phone or text row shows the reach string, verbatim and ungrouped', () => {
	assert.equal(reachFor({ kind: 'phone', number: '+912227546669' }), '+912227546669');
	assert.equal(reachFor({ kind: 'phone', number: '988' }), '988');
	assert.equal(reachFor({ kind: 'sms', number: '741741', keyword: 'HOME' }), '741741');
});

test('a directory row shows the host a person would type on another device', () => {
	assert.equal(reachFor({ kind: 'web', url: 'https://findahelpline.com' }), 'findahelpline.com');
	assert.equal(reachFor({ kind: 'web', url: 'https://www.befrienders.org' }), 'www.befrienders.org');
});

test('a url that will not parse still reads as something, rather than as nothing', () => {
	// An ugly line beats a missing one on the one screen that carries a duty of care.
	assert.equal(reachFor({ kind: 'web', url: 'not a url' }), 'not a url');
});

test('every shipped row has something to show beside its verb', () => {
	for (const resource of shipped) {
		const reach = reachFor(resource.contact);
		assert.ok(
			reach.trim().length > 0,
			`${resource.id} would render "Call  · ${resource.availability}" — no number on screen`
		);
		assert.ok(
			hrefFor(resource.contact).includes(reach),
			`${resource.id} shows ${reach}, which is not what the row links to. The line a person ` +
				`writes down and the thing the tap does are not allowed to be different numbers.`
		);
	}
});

test('the row line is the one Android draws', () => {
	assert.equal(
		crisisRowLine({
			id: 'in-aasra',
			name: 'AASRA',
			description: 'Volunteers who listen.',
			availability: 'Day and night',
			contact: { kind: 'phone', number: '+912227546669' }
		}),
		'Call +912227546669 · Day and night'
	);
	assert.equal(
		crisisRowLine({
			id: 'us-crisis-text',
			name: 'Crisis Text Line',
			description: 'Text with a counsellor.',
			availability: 'Day and night',
			contact: { kind: 'sms', number: '741741', keyword: 'HOME' }
		}),
		'Text 741741 · Day and night'
	);
	assert.equal(
		crisisRowLine({
			id: 'find-a-helpline',
			name: 'Find a Helpline',
			description: 'Helplines near you.',
			availability: 'Opens in your browser',
			contact: { kind: 'web', url: 'https://findahelpline.com' }
		}),
		'Open findahelpline.com · Opens in your browser'
	);
});

test('no shipped row renders a verb with an empty gap where the number goes', () => {
	for (const resource of shipped) {
		const line = crisisRowLine(resource);
		assert.ok(
			line.includes(reachFor(resource.contact)),
			`${resource.id} renders "${line}" — the reach string is missing from the visible line`
		);
		assert.doesNotMatch(line, /\s{2}/, `${resource.id} renders "${line}"`);
	}
});

/* ── region resolution, from the clock and nothing else ──────────────────── */

test('the time zone resolves to the country whose numbers answer there', () => {
	assert.equal(regionForTimeZone('Asia/Kolkata'), 'INDIA');
	assert.equal(regionForTimeZone('Asia/Calcutta'), 'INDIA');
	assert.equal(regionForTimeZone('America/New_York'), 'UNITED_STATES');
	assert.equal(regionForTimeZone('America/Indiana/Knox'), 'UNITED_STATES');
	assert.equal(regionForTimeZone('America/Toronto'), 'CANADA');
	assert.equal(regionForTimeZone('Europe/London'), 'UNITED_KINGDOM');
	assert.equal(regionForTimeZone('Europe/Dublin'), 'IRELAND');
	assert.equal(regionForTimeZone('Australia/Perth'), 'AUSTRALIA');
	assert.equal(regionForTimeZone('Pacific/Auckland'), 'NEW_ZEALAND');
	assert.equal(regionForTimeZone('Asia/Singapore'), 'SINGAPORE');
});

test('an unknown, blank or oddly-cased zone lands on the worldwide directories', () => {
	assert.equal(regionForTimeZone('asia/kolkata'), 'INDIA');
	assert.equal(regionForTimeZone('Europe/Lisbon'), 'INTERNATIONAL');
	assert.equal(regionForTimeZone('Mars/Olympus'), 'INTERNATIONAL');
	assert.equal(regionForTimeZone('   '), 'INTERNATIONAL');
	assert.equal(regionForTimeZone(null), 'INTERNATIONAL');
	assert.equal(regionForTimeZone(undefined), 'INTERNATIONAL');
});

test('no zone maps to a region with no list', () => {
	for (const region of Object.values(CRISIS_TIME_ZONES)) {
		assert.ok(CRISIS_REGIONS.includes(region), `${region} has no listing`);
	}
	for (const [, region] of CRISIS_TIME_ZONE_PREFIXES) {
		assert.ok(CRISIS_REGIONS.includes(region), `${region} has no listing`);
	}
});

test('a stale or hostile region id cannot select a list', () => {
	assert.equal(isCrisisRegion('INDIA'), true);
	assert.equal(isCrisisRegion('ATLANTIS'), false);
	assert.equal(isCrisisRegion(undefined), false);
	// @ts-expect-error — the point is what happens when something untyped arrives.
	assert.deepEqual(listingFor('ATLANTIS'), listingFor('INTERNATIONAL'));
});

test('asking the browser for its zone never throws', () => {
	// It answers with the machine's zone here; what matters is that it cannot be the thing that
	// breaks the screen someone reached at 3am.
	assert.doesNotThrow(() => currentTimeZone());
});
