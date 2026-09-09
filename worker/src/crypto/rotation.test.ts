/**
 * Both rotations, end to end, over an in-memory store that mirrors the guards in
 * 0006_envelope_encryption.sql.
 *
 * The fake is not the proof that the SQL is right — the SQL was executed
 * directly against the live Postgres and is verified there. What this proves is
 * the half the database cannot: that a DEK rotation actually re-encrypts real
 * ciphertext, that both key versions open their own rows during the window, and
 * that a KMS key rotation leaves every ciphertext byte untouched.
 */
import { beforeEach, describe, expect, it } from 'vitest';
import { importDek, openBody, sealBody, type ItemBody } from './envelope';
import {
  LocalDevKeyWrapper,
  type CryptoEnv,
  type KeyWrapper,
  type WrappedKey,
} from './keywrapper';
import {
  beginDekRotation,
  finishDekRotation,
  resealPass,
  rotateKmsKey,
  type ResealCandidate,
  type RotationStore,
} from './rotation';
import { VaultKeyService, type VaultKeyRow, type VaultKeyStore } from './vault-keys';

const VAULT = 'bbbbbbbb-0000-0000-0000-00000000b001';
const ITEMS = [
  '11111111-1111-4111-8111-111111111111',
  '22222222-2222-4222-8222-222222222222',
  '33333333-3333-4333-8333-333333333333',
] as const;

function b64url(bytes: Uint8Array): string {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function devEnv(fill: number): CryptoEnv {
  return { APP_ENV: 'test', DEV_KEY_WRAPPER_ROOT: b64url(new Uint8Array(32).fill(fill)) };
}

function body(n: number): ItemBody {
  return {
    what_happened: `You showed up on day ${n}.`,
    why_it_mattered: `It is the ${n}th time I have thought about it since.`,
  };
}

/* ── the fake, mirroring 0006 ─────────────────────────────────────────── */

interface KeyRow {
  version: number;
  wrapped: WrappedKey;
  state: 'active' | 'retiring' | 'retired';
}
interface ItemRow {
  id: string;
  body: ItemBody | null;
  sealed: Uint8Array | null;
  keyVersion: number | null;
}

class FakeStore implements RotationStore, VaultKeyStore {
  keys: KeyRow[] = [];
  items: ItemRow[] = [];
  syncEpoch = 1;
  materialCalls = 0;

  private live(version: number | null): KeyRow | undefined {
    return this.keys.find(
      (k) =>
        (version === null ? k.state === 'active' : k.version === version) &&
        (k.state === 'active' || k.state === 'retiring'),
    );
  }

  material(_vaultId: string, version: number | null): Promise<VaultKeyRow | null> {
    this.materialCalls += 1;
    const row = this.live(version);
    if (!row) return Promise.resolve(null);
    return Promise.resolve({
      version: row.version,
      wrappedDek: row.wrapped.wrappedDek,
      wrapAlg: row.wrapped.wrapAlg,
      kmsKeyId: row.wrapped.kmsKeyId,
      state: row.state as 'active' | 'retiring',
    });
  }

  provision(_vaultId: string, wrapped: WrappedKey): Promise<number> {
    const active = this.keys.find((k) => k.state === 'active');
    if (active) return Promise.resolve(active.version); // idempotent, as in SQL
    this.keys.push({ version: 1, wrapped, state: 'active' });
    return Promise.resolve(1);
  }

  rewrap(_vaultId: string, version: number, wrapped: WrappedKey): Promise<void> {
    const row = this.keys.find((k) => k.version === version && k.state !== 'retired');
    if (!row) throw new Error('no live key at that version');
    row.wrapped = wrapped; // in place: the version does not move
    return Promise.resolve();
  }

  beginDekRotation(_vaultId: string, wrapped: WrappedKey): Promise<number> {
    if (this.keys.some((k) => k.state === 'retiring')) {
      throw new Error('rotation already in flight');
    }
    const active = this.keys.find((k) => k.state === 'active');
    if (!active) throw new Error('no active key');
    active.state = 'retiring';
    const next = Math.max(...this.keys.map((k) => k.version)) + 1;
    // The SQL CHECK binds wrap_context to (vault_id, key_version); model it.
    if (wrapped.wrapContext.key_version !== String(next)) {
      throw new Error('vault_key_context_bound violation');
    }
    this.keys.push({ version: next, wrapped, state: 'active' });
    return Promise.resolve(next);
  }

  resealBatch(_vaultId: string, limit: number): Promise<readonly ResealCandidate[]> {
    const active = this.keys.find((k) => k.state === 'active');
    return Promise.resolve(
      this.items
        .filter((i) => i.keyVersion !== active?.version)
        .slice(0, limit)
        .map((i) => ({
          itemId: i.id,
          body: i.body,
          bodySealed: i.sealed,
          bodyKeyVersion: i.keyVersion,
        })),
    );
  }

  applyReseal(
    itemId: string,
    _vaultId: string,
    sealed: Uint8Array,
    keyVersion: number,
  ): Promise<boolean> {
    const active = this.keys.find((k) => k.state === 'active');
    if (!active) throw new Error('no active key');
    if (active.version !== keyVersion) throw new Error('not the active version');
    const item = this.items.find((i) => i.id === itemId);
    if (!item || item.keyVersion === keyVersion) return Promise.resolve(false);
    item.body = null;
    item.sealed = sealed;
    item.keyVersion = keyVersion;
    return Promise.resolve(true);
  }

  finishDekRotation(_vaultId: string): Promise<{
    retiredVersion: number | null;
    activeVersion: number;
    syncEpoch: number;
  }> {
    const active = this.keys.find((k) => k.state === 'active');
    if (!active) throw new Error('no active key');
    const retiring = this.keys.find((k) => k.state === 'retiring');
    if (!retiring) {
      return Promise.resolve({
        retiredVersion: null,
        activeVersion: active.version,
        syncEpoch: this.syncEpoch,
      });
    }
    if (this.items.some((i) => i.keyVersion !== active.version)) {
      throw new Error('items still on the old key');
    }
    retiring.state = 'retired';
    this.syncEpoch += 1;
    return Promise.resolve({
      retiredVersion: retiring.version,
      activeVersion: active.version,
      syncEpoch: this.syncEpoch,
    });
  }
}

async function seedSealedVault(
  store: FakeStore,
  service: VaultKeyService,
): Promise<void> {
  await service.provision(VAULT);
  store.items = ITEMS.map((id) => ({ id, body: null, sealed: null, keyVersion: null }));
  const version = await service.activeVersion(VAULT);
  const key = await service.dek(VAULT, version);
  for (const [index, item] of store.items.entries()) {
    item.sealed = await sealBody(key, body(index), {
      vaultId: VAULT,
      itemId: item.id,
      keyVersion: version,
    });
    item.keyVersion = version;
  }
}

/* ── tests ────────────────────────────────────────────────────────────── */

describe('ROTATION ONE — KMS key rotation', () => {
  let store: FakeStore;
  let oldWrapper: KeyWrapper;
  let service: VaultKeyService;

  beforeEach(async () => {
    store = new FakeStore();
    oldWrapper = new LocalDevKeyWrapper(devEnv(1));
    service = new VaultKeyService(store, oldWrapper);
    await seedSealedVault(store, service);
  });

  it('rewraps with a new CMK and rewrites ZERO items', async () => {
    const before = store.items.map((i) => Array.from(i.sealed ?? []).join(','));
    const newWrapper = new LocalDevKeyWrapper(devEnv(2));

    const result = await rotateKmsKey(VAULT, store, oldWrapper, newWrapper, {
      cache: service.cache,
    });

    expect(result.itemsRewritten).toBe(0);
    expect(result.keyVersion).toBe(1);
    expect(result.toKmsKeyId).toBe(newWrapper.id);
    expect(store.items.map((i) => Array.from(i.sealed ?? []).join(','))).toEqual(before);
    expect(store.items.every((i) => i.keyVersion === 1)).toBe(true);
    expect(store.syncEpoch).toBe(1); // no client is forced to resync
    expect(store.keys).toHaveLength(1);
  });

  it('the SAME data key comes back out of the new CMK, so every item still opens', async () => {
    const newWrapper = new LocalDevKeyWrapper(devEnv(2));
    await rotateKmsKey(VAULT, store, oldWrapper, newWrapper, { cache: service.cache });

    const after = new VaultKeyService(store, newWrapper);
    for (const [index, item] of store.items.entries()) {
      await expect(
        after.open(VAULT, item.id, item.keyVersion as number, item.sealed as Uint8Array),
      ).resolves.toEqual(body(index));
    }
  });

  it('verifies against a real ciphertext before writing', async () => {
    const newWrapper = new LocalDevKeyWrapper(devEnv(2));
    const sample = store.items[0] as ItemRow;
    await expect(
      rotateKmsKey(VAULT, store, oldWrapper, newWrapper, {
        verifyAgainst: {
          vaultId: VAULT,
          itemId: sample.id,
          keyVersion: 1,
          sealed: sample.sealed as Uint8Array,
        },
      }),
    ).resolves.toMatchObject({ itemsRewritten: 0 });
  });

  it('REFUSES to write when the rewrapped key would not open live data', async () => {
    // The catastrophic mistake: wrap a different 32 bytes and destroy the vault
    // silently. Postgres cannot see it, so the guard has to be here.
    const good = new LocalDevKeyWrapper(devEnv(2));
    const sabotaged: KeyWrapper = {
      id: good.id,
      alg: good.alg,
      isDevelopmentOnly: true,
      generateDek: (ctx) => good.generateDek(ctx),
      // Wraps a DIFFERENT key than the one it was handed.
      wrap: (_dek, ctx) => good.wrap(crypto.getRandomValues(new Uint8Array(32)), ctx),
      unwrap: (w, ctx) => good.unwrap(w, ctx),
    };
    const before = store.keys[0]?.wrapped.wrappedDek;

    await expect(
      rotateKmsKey(VAULT, store, oldWrapper, sabotaged, {}),
    ).rejects.toMatchObject({ code: 'verify_failed' });
    expect(store.keys[0]?.wrapped.wrappedDek).toBe(before);
  });
});

describe('ROTATION TWO — DEK rotation', () => {
  let store: FakeStore;
  let wrapper: KeyWrapper;
  let service: VaultKeyService;

  beforeEach(async () => {
    store = new FakeStore();
    wrapper = new LocalDevKeyWrapper(devEnv(1));
    service = new VaultKeyService(store, wrapper);
    await seedSealedVault(store, service);
  });

  it('writes a new version, re-encrypts every item, and bumps sync_epoch', async () => {
    const before = store.items.map((i) => Array.from(i.sealed ?? []).join(','));

    const newVersion = await beginDekRotation(VAULT, store, wrapper);
    expect(newVersion).toBe(2);

    const progress = await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {
      batchSize: 2,
    });
    expect(progress).toMatchObject({ newVersion: 2, resealed: 3, complete: true });

    const finished = await finishDekRotation(VAULT, store, service.cache);
    expect(finished).toMatchObject({ retiredVersion: 1, activeVersion: 2 });
    expect(finished.syncEpoch).toBe(2);

    // Every ciphertext actually changed, and every item is on the new version.
    expect(store.items.map((i) => Array.from(i.sealed ?? []).join(','))).not.toEqual(before);
    expect(store.items.every((i) => i.keyVersion === 2)).toBe(true);
    expect(store.items.every((i) => i.body === null)).toBe(true);
  });

  it('BOTH versions decrypt during the window', async () => {
    await beginDekRotation(VAULT, store, wrapper);

    // Old rows still open under v1 while the pass has not reached them.
    const first = store.items[0] as ItemRow;
    await expect(
      service.open(VAULT, first.id, 1, first.sealed as Uint8Array),
    ).resolves.toEqual(body(0));

    // Reseal only the first item, by limiting the batch.
    await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {
      batchSize: 1,
      maxBatches: 1,
    });

    const resealed = store.items.find((i) => i.keyVersion === 2) as ItemRow;
    const untouched = store.items.find((i) => i.keyVersion === 1) as ItemRow;
    expect(resealed).toBeDefined();
    expect(untouched).toBeDefined();

    await expect(
      service.open(VAULT, resealed.id, 2, resealed.sealed as Uint8Array),
    ).resolves.toBeTruthy();
    await expect(
      service.open(VAULT, untouched.id, 1, untouched.sealed as Uint8Array),
    ).resolves.toBeTruthy();
  });

  it('re-sealed bodies keep the two-field structure', async () => {
    await beginDekRotation(VAULT, store, wrapper);
    await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {});
    await finishDekRotation(VAULT, store, service.cache);

    for (const [index, item] of store.items.entries()) {
      const opened = await service.open(VAULT, item.id, 2, item.sealed as Uint8Array);
      expect(opened).toEqual(body(index));
      expect(Object.keys(opened)).toEqual(['what_happened', 'why_it_mattered']);
    }
  });

  it('re-seals under the item’s OWN AAD, so a rotation cannot launder a row swap', async () => {
    // Swap two ciphertexts before the pass runs. The rotation must fail to open
    // them rather than quietly re-seal a message into the wrong row.
    const [a, b] = [store.items[0] as ItemRow, store.items[1] as ItemRow];
    [a.sealed, b.sealed] = [b.sealed, a.sealed];

    await beginDekRotation(VAULT, store, wrapper);
    await expect(
      resealPass(VAULT, store, (v) => service.dek(VAULT, v), {}),
    ).rejects.toMatchObject({ code: 'reseal_failed' });
  });

  it('finish REFUSES while items are still on the old key', async () => {
    await beginDekRotation(VAULT, store, wrapper);
    await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {
      batchSize: 1,
      maxBatches: 1,
    });
    await expect(finishDekRotation(VAULT, store, service.cache)).rejects.toThrow(
      /still on the old key/,
    );
  });

  it('is resumable: a partial pass leaves a readable vault', async () => {
    await beginDekRotation(VAULT, store, wrapper);
    await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {
      batchSize: 1,
      maxBatches: 1,
    });
    // Everything still opens, under whichever version it currently carries.
    for (const [index, item] of store.items.entries()) {
      await expect(
        service.open(VAULT, item.id, item.keyVersion as number, item.sealed as Uint8Array),
      ).resolves.toEqual(body(index));
    }
    const rest = await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {});
    expect(rest.complete).toBe(true);
    await expect(finishDekRotation(VAULT, store, service.cache)).resolves.toMatchObject({
      retiredVersion: 1,
    });
  });

  it('refuses a second concurrent rotation', async () => {
    await beginDekRotation(VAULT, store, wrapper);
    await expect(beginDekRotation(VAULT, store, wrapper)).rejects.toThrow(/in flight/);
  });

  it('drops the retired version from the cache', async () => {
    await beginDekRotation(VAULT, store, wrapper);
    await service.dek(VAULT, 1); // warm v1
    await resealPass(VAULT, store, (v) => service.dek(VAULT, v), {});
    await finishDekRotation(VAULT, store, service.cache);
    expect(service.cache.get(VAULT, 1)).toBeNull();
    // ...and the store will not hand it back either.
    await expect(service.dek(VAULT, 1)).rejects.toMatchObject({ code: 'retired_key' });
  });

  it('seals the very first plaintext bodies through the same loop', async () => {
    // A vault whose items are still plaintext is just a vault whose items are
    // not on the active version — one code path, not two.
    const fresh = new FakeStore();
    const svc = new VaultKeyService(fresh, wrapper);
    await svc.provision(VAULT);
    fresh.items = ITEMS.map((id, index) => ({
      id,
      body: body(index),
      sealed: null,
      keyVersion: null,
    }));

    const progress = await resealPass(VAULT, fresh, (v) => svc.dek(VAULT, v), {});
    expect(progress).toMatchObject({ resealed: 3, complete: true });
    expect(fresh.items.every((i) => i.body === null && i.sealed !== null)).toBe(true);
    for (const [index, item] of fresh.items.entries()) {
      await expect(
        svc.open(VAULT, item.id, 1, item.sealed as Uint8Array),
      ).resolves.toEqual(body(index));
    }
  });
});

describe('VaultKeyService', () => {
  it('unwraps through KMS once, then serves from cache', async () => {
    const store = new FakeStore();
    const wrapper = new LocalDevKeyWrapper(devEnv(1));
    let unwraps = 0;
    const counting: KeyWrapper = {
      id: wrapper.id,
      alg: wrapper.alg,
      isDevelopmentOnly: true,
      generateDek: (c) => wrapper.generateDek(c),
      wrap: (d, c) => wrapper.wrap(d, c),
      unwrap: (w, c) => {
        unwraps += 1;
        return wrapper.unwrap(w, c);
      },
    };
    const service = new VaultKeyService(store, counting);
    await service.provision(VAULT);

    for (let i = 0; i < 50; i += 1) await service.dek(VAULT, 1);
    expect(unwraps).toBe(1);
  });

  it('collapses a concurrent stampede into ONE unwrap', async () => {
    const store = new FakeStore();
    const wrapper = new LocalDevKeyWrapper(devEnv(1));
    let unwraps = 0;
    const counting: KeyWrapper = {
      id: wrapper.id,
      alg: wrapper.alg,
      isDevelopmentOnly: true,
      generateDek: (c) => wrapper.generateDek(c),
      wrap: (d, c) => wrapper.wrap(d, c),
      unwrap: async (w, c) => {
        unwraps += 1;
        await new Promise((r) => setTimeout(r, 5));
        return wrapper.unwrap(w, c);
      },
    };
    const service = new VaultKeyService(store, counting);
    await service.provision(VAULT);

    await Promise.all(Array.from({ length: 40 }, () => service.dek(VAULT, 1)));
    expect(unwraps).toBe(1);
  });

  it('seals and opens against the active version end to end', async () => {
    const store = new FakeStore();
    const wrapper = new LocalDevKeyWrapper(devEnv(1));
    const service = new VaultKeyService(store, wrapper);
    await service.provision(VAULT);

    const item = ITEMS[0];
    const { sealed, keyVersion } = await service.seal(VAULT, item, body(1));
    expect(keyVersion).toBe(1);
    await expect(service.open(VAULT, item, keyVersion, sealed)).resolves.toEqual(body(1));
    // ...and the same ciphertext under a different item id does not open.
    await expect(service.open(VAULT, ITEMS[1], keyVersion, sealed)).rejects.toMatchObject({
      code: 'decrypt_failed',
    });
  });

  it('provision is idempotent', async () => {
    const store = new FakeStore();
    const service = new VaultKeyService(store, new LocalDevKeyWrapper(devEnv(1)));
    expect(await service.provision(VAULT)).toBe(1);
    expect(await service.provision(VAULT)).toBe(1);
    expect(store.keys).toHaveLength(1);
  });

  it('accepts key material handed in by an audited decrypt path, with no extra fetch', async () => {
    const store = new FakeStore();
    const wrapper = new LocalDevKeyWrapper(devEnv(1));
    const service = new VaultKeyService(store, wrapper);
    await service.provision(VAULT);
    const row = (await store.material(VAULT, 1)) as VaultKeyRow;

    const { sealed } = await service.seal(VAULT, ITEMS[0], body(2));
    const cold = new VaultKeyService(store, wrapper);
    const callsBefore = store.materialCalls;
    await expect(cold.open(VAULT, ITEMS[0], 1, sealed, row)).resolves.toEqual(body(2));
    expect(store.materialCalls).toBe(callsBefore);
  });

  it('a key imported for one vault cannot open another vault’s row', async () => {
    const store = new FakeStore();
    const service = new VaultKeyService(store, new LocalDevKeyWrapper(devEnv(1)));
    await service.provision(VAULT);
    const key = await service.dek(VAULT, 1);
    const sealed = await sealBody(key, body(1), {
      vaultId: VAULT,
      itemId: ITEMS[0],
      keyVersion: 1,
    });
    await expect(
      openBody(key, sealed, {
        vaultId: 'bbbbbbbb-0000-0000-0000-00000000b009',
        itemId: ITEMS[0],
        keyVersion: 1,
      }),
    ).rejects.toMatchObject({ code: 'decrypt_failed' });
    await expect(importDek(new Uint8Array(32))).resolves.toBeDefined();
  });
});
