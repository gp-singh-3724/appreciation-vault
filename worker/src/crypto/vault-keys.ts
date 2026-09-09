/**
 * The one place a data key is turned from a database row into something that
 * can open a message body.
 *
 * ── CANONICAL COPY ─────────────────────────────────────────────────────────
 * Duplicated verbatim at web/src/lib/server/crypto/vault-keys.ts;
 * parity.test.ts fails if they diverge. See the header of envelope.ts.
 * ───────────────────────────────────────────────────────────────────────────
 *
 * Three collaborators, all injected: a store (the SECURITY DEFINER functions in
 * 0006), a KeyWrapper (the KMS seam), and a DekCache. Nothing here imports
 * `@supabase/supabase-js`, for the same reason worker/src/db/port.ts does not:
 * the whole envelope path has to be testable with no network and no container.
 */
import { DekCache, type KeyCacheOptions } from './cache';
import {
  importDek,
  openBody,
  sealBody,
  type EnvelopeContext,
  type ItemBody,
} from './envelope';
import {
  wrapContext,
  KeyWrapperError,
  type KeyWrapper,
  type WrappedKey,
} from './keywrapper';

/**
 * One row of `public.vault_key_material()`, or the per-row key columns that
 * `open_for_moderation` / `open_for_export` / `open_for_abuse_review` return
 * alongside each ciphertext.
 */
export interface VaultKeyRow {
  readonly version: number;
  readonly wrappedDek: Uint8Array;
  readonly wrapAlg: string;
  readonly kmsKeyId: string;
  readonly state: 'active' | 'retiring';
}

/**
 * The database seam. Implemented over PostgREST RPC against the service-role
 * key; `null` from `material` means the vault has no live key at that version,
 * which during a rotation means "that version has been retired" and at any
 * other time means "this vault was never provisioned".
 */
export interface VaultKeyStore {
  /** `public.vault_key_material(p_vault_id, p_version)`. */
  material(vaultId: string, version: number | null): Promise<VaultKeyRow | null>;
  /** `public.vault_key_provision(...)`. Returns the active version. */
  provision(vaultId: string, wrapped: WrappedKey): Promise<number>;
}

export type VaultKeyErrorCode = 'no_key' | 'retired_key' | 'unwrap_failed';

export class VaultKeyError extends Error {
  override readonly name = 'VaultKeyError';
  readonly code: VaultKeyErrorCode;

  constructor(message: string, code: VaultKeyErrorCode) {
    super(message);
    this.code = code;
  }
}

export interface VaultKeyServiceOptions extends KeyCacheOptions {
  readonly cache?: DekCache;
}

export class VaultKeyService {
  readonly #store: VaultKeyStore;
  readonly #wrapper: KeyWrapper;
  readonly #cache: DekCache;
  /**
   * In-flight unwraps, deduplicated. Fifty concurrent reads of a cold vault
   * would otherwise be fifty simultaneous KMS calls that all miss the cache
   * before any of them fills it — the classic stampede, and the case where a
   * cache is least helpful precisely when it is most needed.
   */
  readonly #inflight = new Map<string, Promise<CryptoKey>>();

  constructor(store: VaultKeyStore, wrapper: KeyWrapper, options: VaultKeyServiceOptions = {}) {
    this.#store = store;
    this.#wrapper = wrapper;
    this.#cache = options.cache ?? new DekCache(options);
  }

  get cache(): DekCache {
    return this.#cache;
  }

  /** The version every NEW seal must use. */
  async activeVersion(vaultId: string): Promise<number> {
    const row = await this.#store.material(vaultId, null);
    if (!row) {
      throw new VaultKeyError(`vault ${vaultId} has no active key`, 'no_key');
    }
    return row.version;
  }

  /**
   * Mint the first key for a vault. Idempotent end to end: the SQL side returns
   * the existing active version without writing, so a retry after a timeout
   * cannot orphan the first DEK.
   */
  async provision(vaultId: string): Promise<number> {
    const context = wrapContext(vaultId, 1);
    const { dek, wrapped } = await this.#wrapper.generateDek(context);
    try {
      return await this.#store.provision(vaultId, wrapped);
    } finally {
      dek.fill(0);
    }
  }

  /**
   * The data key for one version, unwrapping through KMS only on a cache miss.
   *
   * `row` may be supplied by a caller that already has the key columns in hand —
   * which is exactly what the three audited decrypt paths return, so moderation,
   * export and abuse review need no second database round trip for the key.
   */
  async dek(vaultId: string, version: number, row?: VaultKeyRow): Promise<CryptoKey> {
    const cached = this.#cache.get(vaultId, version);
    if (cached) return cached;

    const id = DekCache.cacheKey(vaultId, version);
    const existing = this.#inflight.get(id);
    if (existing) return existing;

    const pending = this.#load(vaultId, version, row).finally(() => {
      this.#inflight.delete(id);
    });
    this.#inflight.set(id, pending);
    return pending;
  }

  async #load(vaultId: string, version: number, row?: VaultKeyRow): Promise<CryptoKey> {
    const material = row ?? (await this.#store.material(vaultId, version));
    if (!material) {
      throw new VaultKeyError(
        `vault ${vaultId} has no live key at version ${version} (retired keys are never handed out)`,
        'retired_key',
      );
    }
    const context = wrapContext(vaultId, material.version);
    const wrapped: WrappedKey = {
      wrappedDek: material.wrappedDek,
      wrapAlg: material.wrapAlg,
      kmsKeyId: material.kmsKeyId,
      wrapContext: context,
    };

    let raw: Uint8Array;
    try {
      raw = await this.#wrapper.unwrap(wrapped, context);
    } catch (error) {
      const code = error instanceof KeyWrapperError ? error.code : 'unknown';
      throw new VaultKeyError(
        `could not unwrap the data key for vault ${vaultId} v${version} (${code})`,
        'unwrap_failed',
      );
    }
    try {
      const key = await importDek(raw);
      this.#cache.set(vaultId, material.version, key);
      return key;
    } finally {
      // The raw DEK exists for the width of one importKey call and no longer.
      raw.fill(0);
    }
  }

  /** Seal a body under the vault's ACTIVE key. Returns the ciphertext and its version. */
  async seal(
    vaultId: string,
    itemId: string,
    body: ItemBody,
  ): Promise<{ sealed: Uint8Array; keyVersion: number }> {
    const version = await this.activeVersion(vaultId);
    const key = await this.dek(vaultId, version);
    const ctx: EnvelopeContext = { vaultId, itemId, keyVersion: version };
    return { sealed: await sealBody(key, body, ctx), keyVersion: version };
  }

  /**
   * Open a sealed body. The (vaultId, itemId, keyVersion) triple is the AAD, so
   * passing the item's OWN identifiers is not bookkeeping — it is the check.
   */
  async open(
    vaultId: string,
    itemId: string,
    keyVersion: number,
    sealed: Uint8Array,
    row?: VaultKeyRow,
  ): Promise<ItemBody> {
    const key = await this.dek(vaultId, keyVersion, row);
    return openBody(key, sealed, { vaultId, itemId, keyVersion });
  }
}
