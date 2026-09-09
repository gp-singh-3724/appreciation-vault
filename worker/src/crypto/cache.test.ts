import { describe, expect, it } from 'vitest';
import { DekCache } from './cache';
import { importDek } from './envelope';

const VAULT_A = 'bbbbbbbb-0000-0000-0000-00000000b001';
const VAULT_B = 'bbbbbbbb-0000-0000-0000-00000000b009';

async function key(): Promise<CryptoKey> {
  return importDek(crypto.getRandomValues(new Uint8Array(32)));
}

/** A hand-cranked clock, so the TTL is tested without a five-minute test run. */
function clock(): { now: () => number; advance: (ms: number) => void } {
  let t = 1_000_000;
  return { now: () => t, advance: (ms) => void (t += ms) };
}

describe('DekCache', () => {
  it('hits on the second read of the same (vault, version)', async () => {
    const cache = new DekCache();
    const k = await key();
    expect(cache.get(VAULT_A, 1)).toBeNull();
    cache.set(VAULT_A, 1, k);
    expect(cache.get(VAULT_A, 1)).toBe(k);
    expect(cache.stats()).toMatchObject({ hits: 1, misses: 1, size: 1 });
  });

  it('keys by VERSION as well as vault — the rotation window depends on it', async () => {
    // During a DEK rotation a vault has two live versions. Caching by vault
    // alone would hand v2's key to a v1 ciphertext, which then fails to open.
    const cache = new DekCache();
    const v1 = await key();
    const v2 = await key();
    cache.set(VAULT_A, 1, v1);
    cache.set(VAULT_A, 2, v2);
    expect(cache.get(VAULT_A, 1)).toBe(v1);
    expect(cache.get(VAULT_A, 2)).toBe(v2);
    expect(cache.stats().size).toBe(2);
  });

  it('does not leak across vaults', async () => {
    const cache = new DekCache();
    cache.set(VAULT_A, 1, await key());
    expect(cache.get(VAULT_B, 1)).toBeNull();
  });

  it('expires an entry after the TTL', async () => {
    const c = clock();
    const cache = new DekCache({ ttlMs: 60_000, now: c.now });
    cache.set(VAULT_A, 1, await key());
    c.advance(59_999);
    expect(cache.get(VAULT_A, 1)).not.toBeNull();
    c.advance(2);
    expect(cache.get(VAULT_A, 1)).toBeNull();
    expect(cache.stats().expirations).toBe(1);
  });

  it('a hit refreshes recency but NOT the deadline', async () => {
    // Otherwise a busy vault would hold a revoked key forever, and the TTL
    // would stop being an upper bound on how long revocation takes to bite.
    const c = clock();
    const cache = new DekCache({ ttlMs: 60_000, now: c.now });
    cache.set(VAULT_A, 1, await key());
    for (let i = 0; i < 5; i += 1) {
      c.advance(10_000);
      expect(cache.get(VAULT_A, 1)).not.toBeNull();
    }
    c.advance(10_001);
    expect(cache.get(VAULT_A, 1)).toBeNull();
  });

  it('is BOUNDED: evicts least-recently-used past maxEntries', async () => {
    const cache = new DekCache({ maxEntries: 3 });
    for (let v = 1; v <= 3; v += 1) cache.set(VAULT_A, v, await key());
    // Touch v1 so v2 becomes the least recently used.
    expect(cache.get(VAULT_A, 1)).not.toBeNull();
    cache.set(VAULT_A, 4, await key());

    expect(cache.stats().size).toBe(3);
    expect(cache.get(VAULT_A, 2)).toBeNull();
    expect(cache.get(VAULT_A, 1)).not.toBeNull();
    expect(cache.get(VAULT_A, 4)).not.toBeNull();
    expect(cache.stats().evictions).toBe(1);
  });

  it('never grows past the bound under sustained pressure', async () => {
    const cache = new DekCache({ maxEntries: 8 });
    const k = await key();
    for (let v = 1; v <= 500; v += 1) cache.set(VAULT_A, v, k);
    expect(cache.stats().size).toBe(8);
  });

  it('invalidates one version, or a whole vault', async () => {
    const cache = new DekCache();
    cache.set(VAULT_A, 1, await key());
    cache.set(VAULT_A, 2, await key());
    cache.set(VAULT_B, 1, await key());

    expect(cache.invalidate(VAULT_A, 1)).toBe(1);
    expect(cache.get(VAULT_A, 1)).toBeNull();
    expect(cache.get(VAULT_A, 2)).not.toBeNull();

    expect(cache.invalidate(VAULT_A)).toBe(1);
    expect(cache.get(VAULT_A, 2)).toBeNull();
    expect(cache.get(VAULT_B, 1)).not.toBeNull();
  });

  it('treats uuid case as the same vault', async () => {
    const cache = new DekCache();
    cache.set(VAULT_A.toUpperCase(), 1, await key());
    expect(cache.get(VAULT_A, 1)).not.toBeNull();
  });

  it('stores a non-extractable key, so a cache dump cannot leak key bytes', async () => {
    const cache = new DekCache();
    cache.set(VAULT_A, 1, await key());
    const stored = cache.get(VAULT_A, 1);
    expect(stored?.extractable).toBe(false);
    await expect(crypto.subtle.exportKey('raw', stored as CryptoKey)).rejects.toBeInstanceOf(
      Error,
    );
  });

  it('reports counts only, never vault ids', async () => {
    const cache = new DekCache();
    cache.set(VAULT_A, 1, await key());
    const stats = cache.stats();
    expect(JSON.stringify(stats)).not.toContain(VAULT_A);
    expect(Object.keys(stats).sort()).toEqual([
      'evictions',
      'expirations',
      'hits',
      'misses',
      'size',
    ]);
  });
});
