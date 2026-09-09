/**
 * Bounded in-process LRU with a short TTL, for unwrapped data keys.
 *
 * ── CANONICAL COPY ─────────────────────────────────────────────────────────
 * Duplicated verbatim at web/src/lib/server/crypto/cache.ts; parity.test.ts
 * fails if they diverge. See the header of envelope.ts.
 * ───────────────────────────────────────────────────────────────────────────
 *
 * ── Why this is not optional ───────────────────────────────────────────────
 *
 * Without it, every single read of a message body is a KMS Decrypt call. A
 * mature vault is ~50 items (TECH.md §7), so opening a vault would be fifty
 * cross-region round trips to Mumbai. That is three separate failures:
 *
 *   latency       ~30–80ms each, on the path to the thing the product exists
 *                 to show someone at 3am on a bad connection (C1);
 *   cost          KMS is priced per request, and this is the hottest path;
 *   availability  a KMS blip becomes a read outage, and TECH.md C3 makes
 *                 durability the product promise. An unavailable vault is
 *                 indistinguishable from a lost one to the person who needs it.
 *
 * The cache turns that into one KMS call per (vault, key version) per TTL.
 *
 * ── Why the TTL is short, and why it exists at all ─────────────────────────
 *
 * The TTL is the window in which a key stays usable after the authority to use
 * it is gone — a KMS grant revoked during an incident, a vault deleted, a CMK
 * disabled. Short enough that "we cut off access" is true within minutes;
 * long enough that a burst of reads over one vault is one KMS call. Five
 * minutes is the default and it is a knob, not a constant.
 *
 * ── What is stored ─────────────────────────────────────────────────────────
 *
 * A non-extractable `CryptoKey`, never the raw 32 bytes. The raw DEK is dropped
 * the moment it is imported, so a future bug that serialises this cache — a
 * debug dump, an error report, a heap snapshot — cannot spill key material.
 *
 * ── Two versions ───────────────────────────────────────────────────────────
 *
 * The key is `${vaultId}:${keyVersion}`, not `${vaultId}`. During a DEK
 * rotation a vault legitimately has two live versions, and caching by vault
 * alone would either thrash or, far worse, hand back the wrong version's key
 * for a ciphertext that then fails to open.
 */

export interface KeyCacheOptions {
  /** Maximum live entries. Bounded so a busy worker cannot grow without limit. */
  readonly maxEntries?: number;
  /** Milliseconds an entry may be reused before it must be unwrapped again. */
  readonly ttlMs?: number;
  /** Injectable clock, so the TTL is testable without waiting. */
  readonly now?: () => number;
}

interface Entry {
  readonly key: CryptoKey;
  readonly expiresAt: number;
}

export interface KeyCacheStats {
  readonly size: number;
  readonly hits: number;
  readonly misses: number;
  readonly evictions: number;
  readonly expirations: number;
}

const DEFAULT_MAX_ENTRIES = 256;
const DEFAULT_TTL_MS = 5 * 60 * 1000;

/**
 * LRU by Map insertion order: a `Map` preserves it, so re-inserting on hit moves
 * an entry to the end and the eviction victim is always the first key. No
 * linked list, no dependency, and the whole thing fits on a screen — which is
 * the right amount of machinery for a cache of at most a few hundred keys.
 */
export class DekCache {
  readonly #entries = new Map<string, Entry>();
  readonly #maxEntries: number;
  readonly #ttlMs: number;
  readonly #now: () => number;

  #hits = 0;
  #misses = 0;
  #evictions = 0;
  #expirations = 0;

  constructor(options: KeyCacheOptions = {}) {
    this.#maxEntries = Math.max(1, options.maxEntries ?? DEFAULT_MAX_ENTRIES);
    this.#ttlMs = Math.max(1, options.ttlMs ?? DEFAULT_TTL_MS);
    this.#now = options.now ?? (() => Date.now());
  }

  static cacheKey(vaultId: string, keyVersion: number): string {
    return `${vaultId.toLowerCase()}:${keyVersion}`;
  }

  get(vaultId: string, keyVersion: number): CryptoKey | null {
    const id = DekCache.cacheKey(vaultId, keyVersion);
    const entry = this.#entries.get(id);
    if (!entry) {
      this.#misses += 1;
      return null;
    }
    if (entry.expiresAt <= this.#now()) {
      this.#entries.delete(id);
      this.#expirations += 1;
      this.#misses += 1;
      return null;
    }
    // Refresh recency, not the deadline: a hot key must still be re-unwrapped
    // every TTL, or a revoked grant would never take effect on a busy vault.
    this.#entries.delete(id);
    this.#entries.set(id, entry);
    this.#hits += 1;
    return entry.key;
  }

  set(vaultId: string, keyVersion: number, key: CryptoKey): void {
    const id = DekCache.cacheKey(vaultId, keyVersion);
    this.#entries.delete(id);
    this.#entries.set(id, { key, expiresAt: this.#now() + this.#ttlMs });
    while (this.#entries.size > this.#maxEntries) {
      const oldest = this.#entries.keys().next();
      if (oldest.done === true) break;
      this.#entries.delete(oldest.value);
      this.#evictions += 1;
    }
  }

  /**
   * Drop one version, or every version of one vault. Called when a key is
   * retired, when a vault is deleted, and by an operator during an incident.
   */
  invalidate(vaultId: string, keyVersion?: number): number {
    if (keyVersion !== undefined) {
      return this.#entries.delete(DekCache.cacheKey(vaultId, keyVersion)) ? 1 : 0;
    }
    const prefix = `${vaultId.toLowerCase()}:`;
    let dropped = 0;
    for (const id of [...this.#entries.keys()]) {
      if (id.startsWith(prefix)) {
        this.#entries.delete(id);
        dropped += 1;
      }
    }
    return dropped;
  }

  clear(): void {
    this.#entries.clear();
  }

  /** Counts only. Never key ids — a vault id in a metric is a user identifier. */
  stats(): KeyCacheStats {
    return {
      size: this.#entries.size,
      hits: this.#hits,
      misses: this.#misses,
      evictions: this.#evictions,
      expirations: this.#expirations,
    };
  }
}
