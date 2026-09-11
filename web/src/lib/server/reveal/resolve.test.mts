/**
 * Run:  make web-test
 *
 * Secret → payload with a faked store. Three things this proves that source.ts
 * cannot: that a SEALED body opens through the one envelope format and lands
 * on the card; that a collection which has not revealed never reaches
 * `open_for_export` — so no key is touched and no audit row is written for a
 * birthday that has not happened; and that the reveal secret is resolved by
 * the database (0010 `resolve_recipient_link`) and nowhere else — a secret the
 * store does not know is "not a link", and a handover code never opens the
 * reveal even though it is the same table.
 */

import { test } from 'node:test';
import assert from 'node:assert/strict';

import { b64urlEncode } from '../crypto.ts';
import { importDek, sealBody, toPgBytea } from '../crypto/envelope.ts';
import { LocalDevKeyWrapper, wrapContext } from '../crypto/keywrapper.ts';
import type { ExportRow } from './open.ts';
import { resolveReveal, resolveVault } from './resolve.ts';
import { RevealUnavailable, type CollectionRow, type ItemRow } from './source.ts';
import { ServiceRoleError, type RecipientLinkRow, type RecipientStore } from './store.ts';

const KEY = crypto.getRandomValues(new Uint8Array(32));
const VAULT = '11111111-1111-4111-8111-111111111111';
const PERSON = '22222222-2222-4222-8222-222222222222';
const COLLECTION = '33333333-3333-4333-8333-333333333333';
const ITEM = '55555555-5555-4555-8555-555555555555';
const LINK = '66666666-6666-4666-8666-666666666666';
/** What app.mint_secret() produces: two uuids without dashes, 64 hex characters. */
const SECRET = 'a'.repeat(32) + 'b'.repeat(32);
const HANDOVER_CODE = 'c'.repeat(64);

const liveLink: RecipientLinkRow = {
	link_id: LINK,
	kind: 'reveal',
	collection_id: COLLECTION,
	person_id: PERSON,
	vault_id: VAULT,
	person_claimed: false
};

const DEV_ENV = {
	APP_ENV: 'test',
	DEV_KEY_WRAPPER_ROOT: b64urlEncode(crypto.getRandomValues(new Uint8Array(32)))
};

const collection: CollectionRow = {
	id: COLLECTION,
	state: 'revealed',
	occasion: 'birthday',
	reveal_local_date: '2026-03-14',
	recipient_person_id: PERSON,
	recipient_vault_id: VAULT
};

const items: ItemRow[] = [
	{
		id: ITEM,
		author_person_id: 'p-priya',
		body_lang: 'en',
		collection_id: COLLECTION,
		created_at: '2026-03-01T10:00:00Z',
		event_date: null,
		event_date_precision: 'unknown',
		visibility: 'normal',
		moderation_state: 'approved',
		revealed_at: '2026-03-14T03:30:00Z'
	}
];

interface Calls {
	openForExport: number;
}

function fakeStore(
	exportRows: ExportRow[],
	calls: Calls,
	state = 'revealed',
	link: RecipientLinkRow = liveLink
): RecipientStore {
	return {
		async resolveRecipientLink(secret) {
			// The database answers one 42501 for missing, revoked, expired and
			// wrong-kind alike; the fake does the same for anything it was not
			// told about. A handover code resolves as its own kind, as 0010 does
			// not (it refuses) — the stricter fake proves resolve.ts refuses too.
			if (secret === SECRET) return link;
			if (secret === HANDOVER_CODE) return { ...link, kind: 'handover' };
			throw new ServiceRoleError('rpc.resolve_recipient_link', 403, '42501');
		},
		async collection() {
			return { ...collection, state };
		},
		async people() {
			return [
				{ id: PERSON, display_name: 'Ananya', locale: 'en' },
				{ id: 'p-priya', display_name: 'Priya', locale: 'en' }
			];
		},
		async revealedItems() {
			return items;
		},
		async itemMedia() {
			return [];
		},
		async uploadedMedia() {
			return [];
		},
		async openForExport() {
			calls.openForExport += 1;
			return exportRows;
		}
	};
}

async function sealedRow(wrapper: LocalDevKeyWrapper): Promise<ExportRow> {
	const { dek, wrapped } = await wrapper.generateDek(wrapContext(VAULT, 1));
	const key = await importDek(dek);
	const sealed = await sealBody(
		key,
		{ what_happened: 'You drove four hours.', why_it_mattered: 'It was the right thing.' },
		{ vaultId: VAULT, itemId: ITEM, keyVersion: 1 }
	);
	return {
		item_id: ITEM,
		body: null,
		body_sealed: toPgBytea(sealed),
		body_key_version: 1,
		wrapped_dek: toPgBytea(wrapped.wrappedDek),
		wrap_alg: wrapped.wrapAlg,
		kms_key_id: wrapped.kmsKeyId
	};
}

async function revealToken(): Promise<string> {
	return SECRET;
}

test('a sealed body opens through the envelope and lands on the card', async () => {
	const wrapper = new LocalDevKeyWrapper(DEV_ENV);
	const calls = { openForExport: 0 };
	const payload = await resolveReveal(await revealToken(), {
		sessionKey: KEY,
		store: fakeStore([await sealedRow(wrapper)], calls),
		sign: async () => null,
		wrapper: () => wrapper
	});
	assert.ok(payload);
	assert.equal(payload.messages.length, 1);
	assert.equal(payload.messages[0]!.whatHappened, 'You drove four hours.');
	assert.equal(payload.messages[0]!.whyItMattered, 'It was the right thing.');
	assert.equal(payload.messages[0]!.authorName, 'Priya');
	assert.match(payload.vaultPath ?? '', /^\/v\/[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);
	assert.equal(payload.claimable, true);
	assert.equal(calls.openForExport, 1);
});

test('a plaintext body (not yet resealed) is rendered as it stands', async () => {
	const calls = { openForExport: 0 };
	const payload = await resolveReveal(await revealToken(), {
		sessionKey: KEY,
		store: fakeStore(
			[
				{
					item_id: ITEM,
					body: { what_happened: 'plain', why_it_mattered: '' },
					body_sealed: null,
					body_key_version: null,
					wrapped_dek: null,
					wrap_alg: null,
					kms_key_id: null
				}
			],
			calls
		),
		sign: async () => null,
		wrapper: () => {
			throw new Error('no wrapper should be built for a plaintext vault');
		}
	});
	assert.equal(payload?.messages[0]?.whatHappened, 'plain');
});

test('a sealed body under a key that will not open is "not right now", never a missing card', async () => {
	const sealedUnder = new LocalDevKeyWrapper(DEV_ENV);
	const wrongRoot = new LocalDevKeyWrapper({
		APP_ENV: 'test',
		DEV_KEY_WRAPPER_ROOT: b64urlEncode(crypto.getRandomValues(new Uint8Array(32)))
	});
	await assert.rejects(
		resolveReveal(await revealToken(), {
			sessionKey: KEY,
			store: fakeStore([await sealedRow(sealedUnder)], { openForExport: 0 }),
			sign: async () => null,
			wrapper: () => wrongRoot
		}),
		(error: unknown) => error instanceof RevealUnavailable && error.code === 'body_unopenable'
	);
});

test('with no key wrapper configured, a sealed vault is "not right now"', async () => {
	const wrapper = new LocalDevKeyWrapper(DEV_ENV);
	await assert.rejects(
		resolveReveal(await revealToken(), {
			sessionKey: KEY,
			store: fakeStore([await sealedRow(wrapper)], { openForExport: 0 }),
			sign: async () => null,
			wrapper: () => {
				throw new Error('KMS_KEY_ID and KMS_REGION are required');
			}
		}),
		(error: unknown) => error instanceof RevealUnavailable && error.code === 'no_key_wrapper'
	);
});

test('a collection that has not revealed never reaches open_for_export', async () => {
	const calls = { openForExport: 0 };
	const payload = await resolveReveal(await revealToken(), {
		sessionKey: KEY,
		store: fakeStore([], calls, 'scheduled'),
		sign: async () => null,
		wrapper: () => {
			throw new Error('unreachable');
		}
	});
	assert.equal(payload, null);
	assert.equal(calls.openForExport, 0);
});

test('the database refusing the (person, vault) pair is "not a link", not an outage', async () => {
	const store = fakeStore([], { openForExport: 0 });
	store.openForExport = async () => {
		throw new ServiceRoleError('rpc.open_for_export', 403, '42501');
	};
	const payload = await resolveReveal(await revealToken(), {
		sessionKey: KEY,
		store,
		sign: async () => null,
		wrapper: () => {
			throw new Error('unreachable');
		}
	});
	assert.equal(payload, null);
});

test('the database being unreachable is "not right now", not "not a link"', async () => {
	const store = fakeStore([], { openForExport: 0 });
	store.openForExport = async () => {
		throw new ServiceRoleError('rpc.open_for_export', 0, 'transport_failed');
	};
	await assert.rejects(
		resolveReveal(await revealToken(), {
			sessionKey: KEY,
			store,
			sign: async () => null,
			wrapper: () => {
				throw new Error('unreachable');
			}
		}),
		(error: unknown) => error instanceof RevealUnavailable && error.code === 'store_failed'
	);
});

test('the vault path minted by the reveal opens the same vault', async () => {
	const calls = { openForExport: 0 };
	const deps = {
		sessionKey: KEY,
		store: fakeStore(
			[
				{
					item_id: ITEM,
					body: { what_happened: 'plain', why_it_mattered: '' },
					body_sealed: null,
					body_key_version: null,
					wrapped_dek: null,
					wrap_alg: null,
					kms_key_id: null
				}
			],
			calls
		),
		sign: async () => null,
		wrapper: () => {
			throw new Error('unreachable');
		}
	};
	const reveal = await resolveReveal(await revealToken(), deps);
	const vaultToken = reveal!.vaultPath!.slice('/v/'.length);
	const vault = await resolveVault(vaultToken, deps);
	assert.equal(vault?.recipientName, 'Ananya');
	assert.equal(vault?.messages.length, 1);
	// And the reveal secret itself does not open the vault: it is a row, not a
	// signed vault capability.
	assert.equal(await resolveVault(await revealToken(), deps), null);
});

test('a secret the database does not know is "not a link", and touches nothing', async () => {
	const calls = { openForExport: 0 };
	const deps = {
		sessionKey: KEY,
		store: fakeStore([], calls),
		sign: async () => null,
		wrapper: () => {
			throw new Error('unreachable');
		}
	};
	for (const bad of ['d'.repeat(64), 'abc', '', 'dev-preview-birthday', `${SECRET}.x`]) {
		assert.equal(await resolveReveal(bad, deps), null, bad);
	}
	assert.equal(calls.openForExport, 0);
});

test('a handover code is claim authority only: it never opens the reveal', async () => {
	const calls = { openForExport: 0 };
	const payload = await resolveReveal(HANDOVER_CODE, {
		sessionKey: KEY,
		store: fakeStore([], calls),
		sign: async () => null,
		wrapper: () => {
			throw new Error('unreachable');
		}
	});
	assert.equal(payload, null);
	assert.equal(calls.openForExport, 0);
});

test('once the recipient has bound an account, the reveal still opens but is no longer claimable', async () => {
	const calls = { openForExport: 0 };
	const payload = await resolveReveal(SECRET, {
		sessionKey: KEY,
		store: fakeStore(
			[
				{
					item_id: ITEM,
					body: { what_happened: 'plain', why_it_mattered: '' },
					body_sealed: null,
					body_key_version: null,
					wrapped_dek: null,
					wrap_alg: null,
					kms_key_id: null
				}
			],
			calls,
			'revealed',
			{ ...liveLink, person_claimed: true }
		),
		sign: async () => null,
		wrapper: () => {
			throw new Error('unreachable');
		}
	});
	assert.ok(payload);
	assert.equal(payload.messages.length, 1);
	assert.equal(payload.claimable, false);
});

test('the database being unreachable while resolving the secret is "not right now"', async () => {
	const store = fakeStore([], { openForExport: 0 });
	store.resolveRecipientLink = async () => {
		throw new ServiceRoleError('rpc.resolve_recipient_link', 0, 'transport_failed');
	};
	await assert.rejects(
		resolveReveal(SECRET, {
			sessionKey: KEY,
			store,
			sign: async () => null,
			wrapper: () => {
				throw new Error('unreachable');
			}
		}),
		(error: unknown) => error instanceof RevealUnavailable && error.code === 'store_failed'
	);
});
