/**
 * The whole envelope path against a REAL Postgres — the 0006 functions over
 * PostgREST, real ciphertext in `public.item.body_sealed`, both rotations, and
 * the three audited decrypt paths.
 *
 * Everything else in this directory runs against in-memory fakes, which prove
 * the crypto but not that the SQL signatures, the `bytea` wire encoding, the
 * `wrap_context` CHECK or the service_role grants are right. This file is the
 * one that would have caught a renamed parameter.
 *
 * SKIPPED unless the local stack is pointed at explicitly:
 *
 *   AV_LIVE_URL=http://127.0.0.1:54321 \
 *   AV_LIVE_SERVICE_KEY=<supabase status | SERVICE_ROLE_KEY> \
 *   npx vitest run src/crypto/live.test.ts
 *
 * It MUTATES the seeded vault (it seals every body in it), so run it against a
 * freshly reset local database and never against anything real. It skips rather
 * than fails when the variables are absent, so `npm test` stays green on a
 * machine with no stack running.
 */
import { beforeAll, describe, expect, it } from 'vitest';
import { openBody, type ItemBody } from './envelope';
import { LocalDevKeyWrapper } from './keywrapper';
import {
  beginDekRotation,
  finishDekRotation,
  resealPass,
  rotateKmsKey,
} from './rotation';
import { SupabaseVaultKeyStore, type OpenedRow } from './store';
import { VaultKeyService } from './vault-keys';

const URL_ = process.env.AV_LIVE_URL;
const KEY = process.env.AV_LIVE_SERVICE_KEY;
const live = Boolean(URL_ && KEY);

/** Seed identities from supabase/seed.sql. */
const VAULT = 'bbbbbbbb-0000-0000-0000-00000000b001';
const OWNER = 'aaaaaaaa-0000-0000-0000-00000000a001';
const STRANGER = 'aaaaaaaa-0000-0000-0000-00000000a009';

function b64url(bytes: Uint8Array): string {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function devWrapper(fill: number): LocalDevKeyWrapper {
  return new LocalDevKeyWrapper({
    APP_ENV: 'development',
    DEV_KEY_WRAPPER_ROOT: b64url(new Uint8Array(32).fill(fill)),
  });
}

function hex(bytes: Uint8Array): string {
  let out = '';
  for (const byte of bytes) out += byte.toString(16).padStart(2, '0');
  return out;
}

describe.skipIf(!live)('envelope encryption against the live local stack', () => {
  const store = new SupabaseVaultKeyStore({
    supabaseUrl: URL_ as string,
    serviceRoleKey: KEY as string,
  });
  const cmk1 = devWrapper(11);
  const cmk2 = devWrapper(22);
  const service = new VaultKeyService(store, cmk1);

  let sealedRows: OpenedRow[] = [];
  /** Every item in the vault — what the reseal pass must cover. */
  let itemCount = 0;
  /** The subset an owner may read, and therefore the subset export opens. */
  let revealedIds = new Set<string>();
  /** Not yet revealed, not yet moderated: export must never hand these over. */
  let unrevealedIds = new Set<string>();

  async function syncEpoch(): Promise<number> {
    const response = await fetch(
      `${URL_ as string}/rest/v1/vault?id=eq.${VAULT}&select=sync_epoch`,
      { headers: { apikey: KEY as string, authorization: `Bearer ${KEY as string}` } },
    );
    const rows = (await response.json()) as { sync_epoch: number }[];
    return rows[0]?.sync_epoch ?? 0;
  }

  /** Item ids in the seeded vault, split on the reveal gate. service_role, so
   *  this reads the raw table and not what any policy would allow. */
  async function itemIds(revealed: boolean): Promise<Set<string>> {
    const response = await fetch(
      `${URL_ as string}/rest/v1/item?vault_id=eq.${VAULT}` +
        `&revealed_at=${revealed ? 'not.is.null' : 'is.null'}&select=id`,
      { headers: { apikey: KEY as string, authorization: `Bearer ${KEY as string}` } },
    );
    const rows = (await response.json()) as { id: string }[];
    return new Set(rows.map((r) => r.id));
  }

  beforeAll(async () => {
    const version = await service.provision(VAULT);
    expect(version).toBe(1);
    // Idempotent: a retried provision must not mint a second DEK.
    expect(await service.provision(VAULT)).toBe(1);

    const pending = await store.resealBatch(VAULT, 500);
    itemCount = pending.length;
    expect(itemCount).toBeGreaterThan(0);

    // The reseal pass covers the WHOLE vault — an unrevealed body has to be
    // encrypted at rest too. Only the decrypt paths are gated.
    const pass = await resealPass(VAULT, store, (v) => service.dek(VAULT, v), { batchSize: 2 });
    expect(pass).toMatchObject({ complete: true, resealed: itemCount, newVersion: 1 });

    revealedIds = await itemIds(true);
    unrevealedIds = await itemIds(false);
    // The seed has to contain both for this file to be testing anything.
    expect(revealedIds.size).toBeGreaterThan(1);
    expect(unrevealedIds.size).toBeGreaterThan(0);
    expect(revealedIds.size + unrevealedIds.size).toBe(itemCount);

    sealedRows = await store.openForExport(OWNER, VAULT, 'live-test');
  });

  it('export opens the revealed subset only — never past the reveal gate', () => {
    expect(new Set(sealedRows.map((r) => r.itemId))).toEqual(revealedIds);
    expect(sealedRows.length).toBeLessThan(itemCount);
    for (const row of sealedRows) expect(unrevealedIds.has(row.itemId)).toBe(false);
  });

  it('writes real ciphertext into public.item.body_sealed and opens it back', async () => {
    expect(sealedRows).toHaveLength(revealedIds.size);
    for (const row of sealedRows) {
      expect(row.body).toBeNull(); // the plaintext column is empty
      expect(row.bodySealed).not.toBeNull();
      expect((row.bodySealed as Uint8Array)[0]).toBe(0x01);
      expect(row.key).not.toBeNull();

      const body: ItemBody = await service.open(
        VAULT,
        row.itemId,
        row.keyVersion as number,
        row.bodySealed as Uint8Array,
        row.key ?? undefined,
      );
      expect(Object.keys(body)).toEqual(['what_happened', 'why_it_mattered']);
      expect(typeof body.what_happened).toBe('string');
    }
  });

  it('a real stored ciphertext moved to another real item_id FAILS to decrypt', async () => {
    const [a, b] = sealedRows;
    expect(a).toBeDefined();
    expect(b).toBeDefined();
    const dek = await service.dek(VAULT, (a as OpenedRow).keyVersion as number);
    await expect(
      openBody(dek, (a as OpenedRow).bodySealed as Uint8Array, {
        vaultId: VAULT,
        itemId: (b as OpenedRow).itemId,
        keyVersion: (a as OpenedRow).keyVersion as number,
      }),
    ).rejects.toMatchObject({ code: 'decrypt_failed' });
  });

  it('KMS key rotation: new CMK, same version, not one ciphertext byte changed', async () => {
    const before = sealedRows.map((r) => hex(r.bodySealed as Uint8Array));
    const sample = sealedRows[0] as OpenedRow;

    const result = await rotateKmsKey(VAULT, store, cmk1, cmk2, {
      cache: service.cache,
      verifyAgainst: {
        vaultId: VAULT,
        itemId: sample.itemId,
        keyVersion: sample.keyVersion as number,
        sealed: sample.bodySealed as Uint8Array,
      },
    });
    expect(result).toMatchObject({ itemsRewritten: 0, keyVersion: 1 });
    expect(result.toKmsKeyId).toBe(cmk2.id);

    const after = await store.openForExport(OWNER, VAULT, 'live-test');
    expect(after.map((r) => hex(r.bodySealed as Uint8Array))).toEqual(before);

    // ...and the same data key comes back out of the new CMK.
    const svc2 = new VaultKeyService(store, cmk2);
    for (const row of after) {
      await expect(
        svc2.open(VAULT, row.itemId, row.keyVersion as number, row.bodySealed as Uint8Array),
      ).resolves.toBeTruthy();
    }
  });

  it('DEK rotation: two live versions, full re-encrypt, then a sync_epoch bump', async () => {
    const svc2 = new VaultKeyService(store, cmk2);
    const epochBefore = await syncEpoch();

    expect(await beginDekRotation(VAULT, store, cmk2)).toBe(2);

    // Mid-window: rows are still on v1 and still open.
    const mid = (await store.openForExport(OWNER, VAULT, 'live-test'))[0] as OpenedRow;
    expect(mid.keyVersion).toBe(1);
    await expect(
      svc2.open(VAULT, mid.itemId, 1, mid.bodySealed as Uint8Array),
    ).resolves.toBeTruthy();

    const beforeCt = (await store.openForExport(OWNER, VAULT, 'live-test')).map((r) =>
      hex(r.bodySealed as Uint8Array),
    );
    const pass = await resealPass(VAULT, store, (v) => svc2.dek(VAULT, v), { batchSize: 1 });
    expect(pass).toMatchObject({ complete: true, resealed: itemCount, newVersion: 2 });

    const done = await finishDekRotation(VAULT, store, svc2.cache);
    expect(done).toMatchObject({ retiredVersion: 1, activeVersion: 2 });
    expect(await syncEpoch()).toBe(epochBefore + 1);

    const after = await store.openForExport(OWNER, VAULT, 'live-test');
    expect(after.map((r) => hex(r.bodySealed as Uint8Array))).not.toEqual(beforeCt);
    expect(after.every((r) => r.keyVersion === 2)).toBe(true);
    for (const row of after) {
      const body = await svc2.open(
        VAULT,
        row.itemId,
        2,
        row.bodySealed as Uint8Array,
        row.key ?? undefined,
      );
      expect(Object.keys(body)).toEqual(['what_happened', 'why_it_mattered']);
    }

    // The retired key is never handed out again.
    await expect(svc2.dek(VAULT, 1)).rejects.toMatchObject({ code: 'retired_key' });
  });

  it('the audited paths check authority and stay bounded, over the wire', async () => {
    const rows = await store.openForExport(OWNER, VAULT, 'live-test');
    const target = rows[0] as OpenedRow;

    await expect(store.openForExport(STRANGER, VAULT, 'live-test')).rejects.toMatchObject({
      code: '42501',
    });
    await expect(
      store.openForAbuseReview('reviewer@ops', target.itemId, '   '),
    ).rejects.toMatchObject({ code: '22023' });

    const reviewed = await store.openForAbuseReview('reviewer@ops', target.itemId, 'RPT-LIVE');
    expect(reviewed).toHaveLength(1);
    expect(reviewed[0]?.itemId).toBe(target.itemId);
  });
});
