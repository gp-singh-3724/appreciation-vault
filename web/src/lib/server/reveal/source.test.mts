/**
 * Run:  make web-test
 *
 * The product rules of the reveal, against rows. The one that matters most is
 * "nothing is dropped silently": an item that passes every filter and has no
 * opened body must refuse the whole render, never produce a ceremony one card
 * short.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import {
	assembleReveal,
	assembleVault,
	contributorsLine,
	dateLabelFor,
	occasionDateLabelFor,
	RevealUnavailable,
	type CollectionRow,
	type ItemRow,
	type VaultRecords
} from './source.ts';
import type { RecipientClaims } from './token.ts';

const VAULT = '11111111-1111-4111-8111-111111111111';
const PERSON = '22222222-2222-4222-8222-222222222222';
const COLLECTION = '33333333-3333-4333-8333-333333333333';
const OTHER_COLLECTION = '44444444-4444-4444-8444-444444444444';

const claims: RecipientClaims = {
	kind: 'reveal',
	collectionId: COLLECTION,
	vaultId: VAULT,
	personId: PERSON,
	issuedAt: 0
};

const collection: CollectionRow = {
	id: COLLECTION,
	state: 'revealed',
	occasion: 'birthday',
	reveal_local_date: '2026-03-14',
	recipient_person_id: PERSON,
	recipient_vault_id: VAULT
};

function item(id: string, over: Partial<ItemRow> = {}): ItemRow {
	return {
		id,
		author_person_id: 'p-priya',
		body_lang: 'en',
		collection_id: COLLECTION,
		created_at: `2026-03-0${id.slice(-1)}T10:00:00Z`,
		event_date: null,
		event_date_precision: 'unknown',
		visibility: 'normal',
		moderation_state: 'approved',
		revealed_at: '2026-03-14T03:30:00Z',
		...over
	};
}

function records(items: ItemRow[], over: Partial<VaultRecords> = {}): VaultRecords {
	return {
		people: [
			{ id: PERSON, display_name: 'Ananya', locale: 'en' },
			{ id: 'p-priya', display_name: 'Priya', locale: 'en' },
			{ id: 'p-arjun', display_name: 'Arjun', locale: 'en' },
			{ id: 'p-sana', display_name: 'Sana', locale: 'en' },
			{ id: 'p-dev', display_name: 'Dev', locale: 'en' }
		],
		items,
		itemMedia: [],
		media: [],
		bodies: new Map(items.map((i) => [i.id, { what_happened: `wh ${i.id}`, why_it_mattered: '' }])),
		...over
	};
}

const noPhotos = async () => null;

test('only revealed + approved + not-hidden items of THIS collection are rendered, oldest first', async () => {
	const items = [
		item('i3'),
		item('i1'),
		item('i2', { moderation_state: 'pending', revealed_at: null }),
		item('i4', { visibility: 'hidden' }),
		item('i5', { collection_id: OTHER_COLLECTION }),
		item('i6', { revealed_at: null }),
		item('i7', { visibility: 'archived' })
	];
	const payload = await assembleReveal({
		claims,
		collection,
		records: records(items),
		sign: noPhotos,
		vaultPath: '/v/x.y',
		claimable: true
	});
	assert.ok(payload);
	assert.deepEqual(
		payload.messages.map((m) => m.id),
		['i1', 'i3', 'i7']
	);
	assert.equal(payload.recipientName, 'Ananya');
	assert.equal(payload.occasion, 'birthday');
	assert.equal(payload.occasionDateLabel, '14 March');
	assert.equal(payload.vaultPath, '/v/x.y');
	assert.equal(payload.alreadyOpened, false);
});

test('a collection that has not revealed resolves to nothing — not to an early reveal', async () => {
	for (const state of ['draft', 'collecting', 'moderating', 'scheduled', 'cancelled']) {
		const payload = await assembleReveal({
			claims,
			collection: { ...collection, state },
			records: records([item('i1')]),
			sign: noPhotos,
			vaultPath: null,
			claimable: true
		});
		assert.equal(payload, null, state);
	}
});

test("the token's ids are re-checked against the collection row", async () => {
	const wrongVault = { ...collection, recipient_vault_id: OTHER_COLLECTION };
	const wrongPerson = { ...collection, recipient_person_id: OTHER_COLLECTION };
	const wrongCollection = { ...collection, id: OTHER_COLLECTION };
	for (const row of [wrongVault, wrongPerson, wrongCollection]) {
		const payload = await assembleReveal({
			claims,
			collection: row,
			records: records([item('i1')]),
			sign: noPhotos,
			vaultPath: null,
			claimable: true
		});
		assert.equal(payload, null);
	}
});

test('THE ONE THAT MATTERS: an item without an opened body refuses the whole render', async () => {
	const items = [item('i1'), item('i2'), item('i3')];
	const partial = records(items);
	const bodies = new Map(partial.bodies);
	bodies.delete('i2');
	await assert.rejects(
		assembleReveal({
			claims,
			collection,
			records: { ...partial, bodies },
			sign: noPhotos,
			vaultPath: null,
			claimable: true
		}),
		(error: unknown) => error instanceof RevealUnavailable && error.code === 'body_missing'
	);
});

test('the sealed line names at most three and counts the rest as an integer for copy.ts to spell', async () => {
	const items = [
		item('i1', { author_person_id: 'p-priya' }),
		item('i2', { author_person_id: 'p-arjun' }),
		item('i3', { author_person_id: 'p-priya' }),
		item('i4', { author_person_id: 'p-sana' }),
		item('i5', { author_person_id: 'p-dev' })
	];
	const payload = await assembleReveal({
		claims,
		collection,
		records: records(items),
		sign: noPhotos,
		vaultPath: null,
		claimable: true
	});
	assert.ok(payload);
	assert.deepEqual(payload.namedContributors, ['Priya', 'Arjun', 'Sana']);
	assert.equal(payload.otherContributorCount, 1);
	assert.deepEqual(contributorsLine([]), { named: [], others: 0 });
});

test('only an UPLOADED object becomes a photo, and its URL is minted per render', async () => {
	const signed: string[] = [];
	const items = [item('i1'), item('i2')];
	const payload = await assembleReveal({
		claims,
		collection,
		records: records(items, {
			itemMedia: [
				{ item_id: 'i1', media_id: 'm-pending', ordinal: 0 },
				{ item_id: 'i2', media_id: 'm-second', ordinal: 1 },
				{ item_id: 'i2', media_id: 'm-first', ordinal: 0 }
			],
			media: [
				{ id: 'm-pending', r2_key: 'collections/x/pending.webp', state: 'pending' },
				{ id: 'm-first', r2_key: 'collections/x/first.webp', state: 'uploaded' },
				{ id: 'm-second', r2_key: 'collections/x/second.webp', state: 'uploaded' }
			]
		}),
		sign: async (key) => {
			signed.push(key);
			return `https://signed.example/${key}?sig`;
		},
		vaultPath: null,
		claimable: true
	});
	assert.ok(payload);
	assert.equal(payload.messages[0]!.photoUrl, null);
	assert.equal(payload.messages[1]!.photoUrl, 'https://signed.example/collections/x/first.webp?sig');
	assert.deepEqual(signed, ['collections/x/first.webp']);
});

test('date labels follow event_date_precision, and fall back to the month written', () => {
	assert.equal(
		dateLabelFor(item('i1', { event_date: '2024-03-14', event_date_precision: 'day' }), 'en'),
		'14 March 2024'
	);
	assert.equal(
		dateLabelFor(item('i1', { event_date: '2024-03-14', event_date_precision: 'month' }), 'en'),
		'March 2024'
	);
	assert.equal(
		dateLabelFor(item('i1', { event_date: '2024-03-14', event_date_precision: 'year' }), 'en'),
		'2024'
	);
	assert.equal(dateLabelFor(item('i1', { created_at: '2026-03-01T10:00:00Z' }), 'en'), 'March 2026');
	assert.equal(occasionDateLabelFor('2026-03-14', 'en'), '14 March');
	assert.equal(occasionDateLabelFor('not a date', 'en'), null);
	// A locale Intl does not know falls back rather than throwing.
	assert.equal(typeof dateLabelFor(item('i1'), 'xx-INVALID-!!'), 'string');
});

test('the vault shows every revealed item still in rotation, across collections', async () => {
	const items = [
		item('i1'),
		item('i2', { collection_id: OTHER_COLLECTION }),
		item('i3', { visibility: 'archived' }),
		item('i4', { visibility: 'hidden' }),
		item('i5', { revealed_at: null }),
		item('i6', { collection_id: null, author_person_id: PERSON })
	];
	const payload = await assembleVault({
		claims: { ...claims, kind: 'vault', collectionId: null },
		records: records(items),
		sign: noPhotos
	});
	assert.ok(payload);
	assert.deepEqual(
		payload.messages.map((m) => m.id),
		['i1', 'i2', 'i6']
	);
	assert.equal(payload.messages[2]!.authorName, 'Ananya');
});

test('a reveal token presented to the vault assembler, or vice versa, is nothing', async () => {
	assert.equal(
		await assembleVault({ claims, records: records([item('i1')]), sign: noPhotos }),
		null
	);
	assert.equal(
		await assembleReveal({
			claims: { ...claims, kind: 'vault', collectionId: null },
			collection,
			records: records([item('i1')]),
			sign: noPhotos,
			vaultPath: null,
			claimable: true
		}),
		null
	);
});
