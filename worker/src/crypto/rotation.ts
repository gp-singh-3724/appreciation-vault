/**
 * THE TWO ROTATIONS. They are different operations with different costs,
 * different blast radii and different failure modes, and conflating them is the
 * mistake this file exists to prevent.
 *
 *   ┌───────────────────┬──────────────────────┬──────────────────────────────┐
 *   │                   │ KMS KEY ROTATION     │ DEK ROTATION                 │
 *   ├───────────────────┼──────────────────────┼──────────────────────────────┤
 *   │ what changes      │ the CMK              │ the per-vault data key       │
 *   │ vault_key rows    │ 1 UPDATE in place    │ 1 UPDATE + 1 INSERT          │
 *   │ key_version       │ UNCHANGED            │ N → N+1                      │
 *   │ item rewrites     │ ZERO                 │ every item in the vault      │
 *   │ sync_epoch        │ untouched            │ BUMPED at the end            │
 *   │ clients notice    │ no                   │ yes — a full resync          │
 *   │ cost              │ 2 KMS calls / vault  │ O(items) KMS-free crypto     │
 *   │ run it            │ on a schedule        │ on suspicion of compromise   │
 *   └───────────────────┴──────────────────────┴──────────────────────────────┘
 *
 * The reason to keep both: KMS key rotation is what you actually want on a
 * calendar, because it is nearly free and it satisfies every "rotate your keys"
 * control. DEK rotation is what you need after an incident, because rotating
 * the CMK does nothing at all for a leaked DEK — the item ciphertexts are still
 * readable by whoever holds it. A system with only the cheap rotation has no
 * answer to a real compromise; a system with only the expensive one never
 * rotates.
 *
 * This module is worker-only (no web copy): both operations are batch jobs, and
 * the web app must never be the thing re-encrypting a vault mid-request.
 */
import { DekCache } from './cache';
import { importDek, openBody, sealBody, type ItemBody } from './envelope';
import { wrapContext, type KeyWrapper, type WrappedKey } from './keywrapper';
import type { VaultKeyRow } from './vault-keys';

/** One row of `public.vault_key_reseal_batch()`. */
export interface ResealCandidate {
  readonly itemId: string;
  /** Present while the item is still plaintext (the first-ever seal). */
  readonly body: ItemBody | null;
  /** Present once the item has been sealed under some version. */
  readonly bodySealed: Uint8Array | null;
  readonly bodyKeyVersion: number | null;
}

/** The 0006 functions this module drives, as a port. No supabase-js in here. */
export interface RotationStore {
  material(vaultId: string, version: number | null): Promise<VaultKeyRow | null>;
  /** `public.vault_key_rewrap(...)`. */
  rewrap(vaultId: string, version: number, wrapped: WrappedKey): Promise<void>;
  /** `public.vault_key_begin_dek_rotation(...)`. Returns the new version. */
  beginDekRotation(vaultId: string, wrapped: WrappedKey): Promise<number>;
  /** `public.vault_key_reseal_batch(...)`. */
  resealBatch(vaultId: string, limit: number): Promise<readonly ResealCandidate[]>;
  /** `public.vault_key_apply_reseal(...)`. True if a row moved. */
  applyReseal(
    itemId: string,
    vaultId: string,
    sealed: Uint8Array,
    keyVersion: number,
  ): Promise<boolean>;
  /** `public.vault_key_finish_dek_rotation(...)`. */
  finishDekRotation(vaultId: string): Promise<{
    retiredVersion: number | null;
    activeVersion: number;
    syncEpoch: number;
  }>;
}

export type RotationErrorCode = 'no_key' | 'verify_failed' | 'reseal_failed' | 'stalled';

export class RotationError extends Error {
  override readonly name = 'RotationError';
  readonly code: RotationErrorCode;

  constructor(message: string, code: RotationErrorCode) {
    super(message);
    this.code = code;
  }
}

/* ─────────────────────────────────────────────────────────────────────────
 * ROTATION ONE — KMS KEY ROTATION
 *
 * Unwrap the DEK with the old CMK, wrap the SAME 32 bytes with the new one,
 * UPDATE the row in place. Zero item rewrites, because not a single ciphertext
 * changes: the data key is byte-identical, only its wrapper moved.
 *
 * The dangerous mistake here is silent and total: if the bytes written back are
 * not the bytes that came out, every item in the vault becomes permanently
 * unreadable and nothing complains until someone opens their vault. Postgres
 * cannot catch it (it never sees either plaintext key), so this verifies the
 * round trip in memory BEFORE the UPDATE — unwrap the newly-wrapped blob and
 * check it still opens a real ciphertext from this vault.
 * ───────────────────────────────────────────────────────────────────────── */

export interface KmsRotationResult {
  readonly vaultId: string;
  readonly keyVersion: number;
  readonly fromKmsKeyId: string;
  readonly toKmsKeyId: string;
  readonly itemsRewritten: 0;
}

export async function rotateKmsKey(
  vaultId: string,
  store: RotationStore,
  oldWrapper: KeyWrapper,
  newWrapper: KeyWrapper,
  options: { readonly cache?: DekCache; readonly verifyAgainst?: VerifySample } = {},
): Promise<KmsRotationResult> {
  const row = await store.material(vaultId, null);
  if (!row) {
    throw new RotationError(`vault ${vaultId} has no active key to rewrap`, 'no_key');
  }
  const context = wrapContext(vaultId, row.version);

  const raw = await oldWrapper.unwrap(
    {
      wrappedDek: row.wrappedDek,
      wrapAlg: row.wrapAlg,
      kmsKeyId: row.kmsKeyId,
      wrapContext: context,
    },
    context,
  );

  try {
    const rewrapped = await newWrapper.wrap(raw, context);

    // Prove the new blob unwraps to the same key before anything is persisted.
    const check = await newWrapper.unwrap(rewrapped, context);
    try {
      if (!equalBytes(raw, check)) {
        throw new RotationError(
          'rewrap round trip produced a different data key; refusing to write — every item in this vault would become unreadable',
          'verify_failed',
        );
      }
      if (options.verifyAgainst) {
        await verifyOpens(check, options.verifyAgainst);
      }
    } finally {
      check.fill(0);
    }

    await store.rewrap(vaultId, row.version, rewrapped);
  } finally {
    raw.fill(0);
  }

  // The cached CryptoKey is still correct (same DEK), but the row it came from
  // has changed, so drop it rather than reason about whether that matters.
  options.cache?.invalidate(vaultId, row.version);

  return {
    vaultId,
    keyVersion: row.version,
    fromKmsKeyId: row.kmsKeyId,
    toKmsKeyId: newWrapper.id,
    itemsRewritten: 0,
  };
}

/**
 * A real ciphertext from the vault, used to prove a rewrapped DEK still opens
 * live data. Optional but strongly recommended: the byte-equality check above
 * proves the unwrap is self-consistent; this proves it is consistent with the
 * database.
 */
export interface VerifySample {
  readonly itemId: string;
  readonly vaultId: string;
  readonly keyVersion: number;
  readonly sealed: Uint8Array;
}

async function verifyOpens(rawDek: Uint8Array, sample: VerifySample): Promise<void> {
  const key = await importDek(rawDek);
  try {
    await openBody(key, sample.sealed, {
      vaultId: sample.vaultId,
      itemId: sample.itemId,
      keyVersion: sample.keyVersion,
    });
  } catch {
    throw new RotationError(
      'the rewrapped data key does not open an existing item in this vault; refusing to write',
      'verify_failed',
    );
  }
}

/* ─────────────────────────────────────────────────────────────────────────
 * ROTATION TWO — DEK ROTATION
 *
 * Three phases, and they are separate calls on purpose: the middle one is long,
 * resumable and interruptible, and the guards in 0006 mean an interrupted run
 * leaves a vault that still reads correctly (two live key versions) rather than
 * a vault that half-works.
 *
 *   begin    new DEK → new version, old version → 'retiring'. Both decrypt.
 *   reseal   background pass, batch by batch, until nothing is left on the old
 *            version. Every write is guarded by the active version in SQL, so a
 *            batch read before another rotation began cannot write a stale key.
 *   finish   refuses while anything remains; then retires the old version and
 *            BUMPS vault.sync_epoch so every client full-resyncs.
 *
 * Why the epoch bump: a device that synced mid-rotation holds a mix of two key
 * versions in its local SQLCipher database (TECH.md §6.3). The cheapest correct
 * answer to "which of my rows are stale" is "all of them", and C1 makes the
 * local database the read source of truth, so it must not be left holding
 * ciphertext under a key the server has retired.
 * ───────────────────────────────────────────────────────────────────────── */

export interface DekRotationProgress {
  readonly newVersion: number;
  readonly resealed: number;
  readonly batches: number;
  readonly complete: boolean;
}

export interface DekRotationResult extends DekRotationProgress {
  readonly retiredVersion: number | null;
  readonly syncEpoch: number;
}

export async function beginDekRotation(
  vaultId: string,
  store: RotationStore,
  wrapper: KeyWrapper,
): Promise<number> {
  // The wrap context must name the version the new key will occupy (0006's
  // vault_key_context_bound CHECK), so the version is predicted here and the
  // database allocates the same one. If the two ever disagree, the CHECK rejects
  // the INSERT and the rotation fails loudly — which is the outcome to want,
  // since a wrap context that does not match its row would make the wrapped DEK
  // unrecoverable at the next unwrap.
  const current = await store.material(vaultId, null);
  if (!current) throw new RotationError(`vault ${vaultId} has no active key`, 'no_key');

  const context = wrapContext(vaultId, current.version + 1);
  const { dek, wrapped } = await wrapper.generateDek(context);
  try {
    return await store.beginDekRotation(vaultId, wrapped);
  } finally {
    dek.fill(0);
  }
}

/**
 * One bounded pass of the re-encrypt. Returns how much moved so the caller can
 * loop until `complete`, or stop and resume in the next scheduled run — which
 * is what makes this safe to run from a Worker with a wall-clock budget.
 *
 * Every item is opened under its OWN AAD and re-sealed under its OWN AAD, so a
 * rotation cannot launder a row-swap: an item whose ciphertext was tampered with
 * fails to open here and is reported rather than silently re-sealed.
 */
export async function resealPass(
  vaultId: string,
  store: RotationStore,
  keyFor: (version: number) => Promise<CryptoKey>,
  options: { readonly batchSize?: number; readonly maxBatches?: number } = {},
): Promise<DekRotationProgress> {
  const batchSize = Math.min(Math.max(options.batchSize ?? 200, 1), 1000);
  const maxBatches = Math.max(options.maxBatches ?? 20, 1);

  const active = await store.material(vaultId, null);
  if (!active) throw new RotationError(`vault ${vaultId} has no active key`, 'no_key');
  const newKey = await keyFor(active.version);

  let resealed = 0;
  let batches = 0;
  let complete = false;

  for (; batches < maxBatches; batches += 1) {
    const candidates = await store.resealBatch(vaultId, batchSize);
    if (candidates.length === 0) {
      complete = true;
      break;
    }
    let movedThisBatch = 0;
    for (const candidate of candidates) {
      const body = await plaintextOf(candidate, vaultId, keyFor);
      const sealed = await sealBody(newKey, body, {
        vaultId,
        itemId: candidate.itemId,
        keyVersion: active.version,
      });
      if (await store.applyReseal(candidate.itemId, vaultId, sealed, active.version)) {
        resealed += 1;
        movedThisBatch += 1;
      }
    }
    if (movedThisBatch === 0) {
      // The batch came back non-empty and nothing moved: another rotation
      // started underneath us, or a guard is rejecting every write. Looping
      // would spin forever against the database.
      throw new RotationError(
        `reseal pass for vault ${vaultId} is not making progress (${candidates.length} candidates, 0 written)`,
        'stalled',
      );
    }
  }

  return { newVersion: active.version, resealed, batches, complete };
}

async function plaintextOf(
  candidate: ResealCandidate,
  vaultId: string,
  keyFor: (version: number) => Promise<CryptoKey>,
): Promise<ItemBody> {
  if (candidate.body) return candidate.body;
  if (!candidate.bodySealed || candidate.bodyKeyVersion === null) {
    throw new RotationError(
      `item ${candidate.itemId} has neither a plaintext nor a sealed body`,
      'reseal_failed',
    );
  }
  const oldKey = await keyFor(candidate.bodyKeyVersion);
  try {
    return await openBody(oldKey, candidate.bodySealed, {
      vaultId,
      itemId: candidate.itemId,
      keyVersion: candidate.bodyKeyVersion,
    });
  } catch {
    throw new RotationError(
      `item ${candidate.itemId} failed to open under key v${candidate.bodyKeyVersion}; it is not re-sealed and the retiring key stays live`,
      'reseal_failed',
    );
  }
}

export async function finishDekRotation(
  vaultId: string,
  store: RotationStore,
  cache?: DekCache,
): Promise<{ retiredVersion: number | null; activeVersion: number; syncEpoch: number }> {
  const result = await store.finishDekRotation(vaultId);
  if (result.retiredVersion !== null) {
    // The retired version's key must not survive in memory: `vault_key_material`
    // will never hand it out again, and the cache is the only other place it
    // could still be reachable from.
    cache?.invalidate(vaultId, result.retiredVersion);
  }
  return result;
}

function equalBytes(a: Uint8Array, b: Uint8Array): boolean {
  if (a.byteLength !== b.byteLength) return false;
  let diff = 0;
  for (let i = 0; i < a.byteLength; i += 1) diff |= (a[i] ?? 0) ^ (b[i] ?? 0);
  return diff === 0;
}
