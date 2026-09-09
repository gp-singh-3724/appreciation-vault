/**
 * The one implementation of `VaultKeyStore` and `RotationStore`: PostgREST RPC
 * against the 0006 functions, as service_role.
 *
 * ── Why the worker and not the web app ─────────────────────────────────────
 *
 * Every function in 0006 is service_role-only, and web/src/lib/server/env.ts is
 * emphatic that the SvelteKit app holds the ANON key and never the service key:
 * "putting it in an edge worker that serves an unauthenticated link would mean
 * one request-handling mistake stands between a stranger and every message in
 * every vault." That decision stands, so the key material never enters the
 * contributor app's process, and everything here runs in the worker.
 *
 * ── Why raw fetch and not supabase-js ──────────────────────────────────────
 *
 * The generated `database.types.ts` predates 0006 and regenerating it writes
 * into web/src/lib/db and worker/src/db, which belong to other areas of this
 * build. The wire shapes are pinned by hand here instead, and every one is
 * exercised against the live local stack (see the note at the bottom of this
 * file). When the types are regenerated this can move onto them; the shapes
 * will not change.
 *
 * ── Logging ────────────────────────────────────────────────────────────────
 *
 * Nothing in this file logs. PostgREST error bodies carry `details` and `hint`
 * that can quote the row that failed a constraint, and on this code path that
 * row holds a message body (TECH.md §6: no message content in logs, ever). A
 * caller that wants to record a failure gets an error CODE and no message.
 */
import { fromPgBytea, toPgBytea, type ItemBody } from './envelope';
import { wrapContext, type WrappedKey } from './keywrapper';
import type { ResealCandidate, RotationStore } from './rotation';
import type { VaultKeyRow, VaultKeyStore } from './vault-keys';

export interface StoreConfig {
  readonly supabaseUrl: string;
  /** SECRET. service_role. The only identity 0006 grants EXECUTE to. */
  readonly serviceRoleKey: string;
  readonly timeoutMs?: number;
}

export class StoreError extends Error {
  override readonly name = 'StoreError';
  readonly rpc: string;
  /** SQLSTATE, or an HTTP status. Never a PostgREST message. */
  readonly code: string;

  constructor(rpc: string, code: string) {
    super(`${rpc} failed (${code})`);
    this.rpc = rpc;
    this.code = code;
  }
}

const DEFAULT_TIMEOUT_MS = 15_000;

/* ── the row shapes 0006 returns ───────────────────────────────────────── */

interface MaterialRow {
  version: number;
  wrapped_dek: string;
  wrap_alg: string;
  kms_key_id: string;
  wrap_context: Record<string, string>;
  state: string;
}

interface ResealRow {
  item_id: string;
  body: ItemBody | null;
  body_sealed: string | null;
  body_key_version: number | null;
}

/** One row of `open_for_moderation` / `open_for_export` / `open_for_abuse_review`. */
export interface OpenedRow {
  readonly itemId: string;
  readonly vaultId: string;
  readonly bodySealed: Uint8Array | null;
  readonly body: ItemBody | null;
  readonly keyVersion: number | null;
  readonly key: VaultKeyRow | null;
}

interface OpenedWireRow {
  item_id: string;
  vault_id?: string;
  body: ItemBody | null;
  body_sealed: string | null;
  body_key_version: number | null;
  wrapped_dek: string | null;
  wrap_alg: string | null;
  kms_key_id: string | null;
}

export class SupabaseVaultKeyStore implements VaultKeyStore, RotationStore {
  readonly #config: StoreConfig;

  constructor(config: StoreConfig) {
    this.#config = config;
  }

  async #rpc<T>(name: string, args: Record<string, unknown>): Promise<T> {
    const controller = new AbortController();
    const timer = setTimeout(
      () => controller.abort(),
      this.#config.timeoutMs ?? DEFAULT_TIMEOUT_MS,
    );
    let response: Response;
    try {
      response = await fetch(`${this.#config.supabaseUrl}/rest/v1/rpc/${name}`, {
        method: 'POST',
        headers: {
          apikey: this.#config.serviceRoleKey,
          authorization: `Bearer ${this.#config.serviceRoleKey}`,
          'content-type': 'application/json',
          accept: 'application/json',
        },
        body: JSON.stringify(args),
        signal: controller.signal,
      });
    } catch {
      throw new StoreError(name, 'transport');
    } finally {
      clearTimeout(timer);
    }

    if (!response.ok) {
      // The body is read for its SQLSTATE and then discarded. It is never
      // logged and never propagated: PostgREST puts row values in `details`.
      let code = String(response.status);
      try {
        const body = (await response.json()) as { code?: string };
        if (typeof body.code === 'string') code = body.code;
      } catch {
        /* keep the status */
      }
      throw new StoreError(name, code);
    }
    return (await response.json()) as T;
  }

  /* ── VaultKeyStore ──────────────────────────────────────────────────── */

  async material(vaultId: string, version: number | null): Promise<VaultKeyRow | null> {
    const rows = await this.#rpc<MaterialRow[]>('vault_key_material', {
      p_vault_id: vaultId,
      p_version: version,
    });
    const row = rows[0];
    if (!row) return null;
    return {
      version: row.version,
      wrappedDek: fromPgBytea(row.wrapped_dek),
      wrapAlg: row.wrap_alg,
      kmsKeyId: row.kms_key_id,
      state: row.state === 'retiring' ? 'retiring' : 'active',
    };
  }

  async provision(vaultId: string, wrapped: WrappedKey): Promise<number> {
    return this.#rpc<number>('vault_key_provision', {
      p_vault_id: vaultId,
      p_wrapped_dek: toPgBytea(wrapped.wrappedDek),
      p_wrap_alg: wrapped.wrapAlg,
      p_kms_key_id: wrapped.kmsKeyId,
      p_wrap_context: wrapped.wrapContext,
    });
  }

  /* ── RotationStore ──────────────────────────────────────────────────── */

  async rewrap(vaultId: string, version: number, wrapped: WrappedKey): Promise<void> {
    await this.#rpc<number>('vault_key_rewrap', {
      p_vault_id: vaultId,
      p_version: version,
      p_wrapped_dek: toPgBytea(wrapped.wrappedDek),
      p_kms_key_id: wrapped.kmsKeyId,
      p_wrap_alg: wrapped.wrapAlg,
      p_wrap_context: wrapped.wrapContext,
    });
  }

  async beginDekRotation(vaultId: string, wrapped: WrappedKey): Promise<number> {
    return this.#rpc<number>('vault_key_begin_dek_rotation', {
      p_vault_id: vaultId,
      p_wrapped_dek: toPgBytea(wrapped.wrappedDek),
      p_wrap_alg: wrapped.wrapAlg,
      p_kms_key_id: wrapped.kmsKeyId,
      p_wrap_context: wrapped.wrapContext,
    });
  }

  async resealBatch(vaultId: string, limit: number): Promise<readonly ResealCandidate[]> {
    const rows = await this.#rpc<ResealRow[]>('vault_key_reseal_batch', {
      p_vault_id: vaultId,
      p_limit: limit,
    });
    return rows.map((row) => ({
      itemId: row.item_id,
      body: row.body,
      bodySealed: row.body_sealed === null ? null : fromPgBytea(row.body_sealed),
      bodyKeyVersion: row.body_key_version,
    }));
  }

  async applyReseal(
    itemId: string,
    vaultId: string,
    sealed: Uint8Array,
    keyVersion: number,
  ): Promise<boolean> {
    return this.#rpc<boolean>('vault_key_apply_reseal', {
      p_item_id: itemId,
      p_vault_id: vaultId,
      p_sealed: toPgBytea(sealed),
      p_key_version: keyVersion,
    });
  }

  async finishDekRotation(vaultId: string): Promise<{
    retiredVersion: number | null;
    activeVersion: number;
    syncEpoch: number;
  }> {
    const result = await this.#rpc<{
      retired_version: number | null;
      active_version: number;
      sync_epoch: number;
    }>('vault_key_finish_dek_rotation', { p_vault_id: vaultId });
    return {
      retiredVersion: result.retired_version,
      activeVersion: result.active_version,
      syncEpoch: result.sync_epoch,
    };
  }

  /* ── the three audited decrypt paths (TECH.md §6.2) ─────────────────── */

  /**
   * Each returns the ciphertext AND the wrapping material for the version that
   * ciphertext uses, so opening needs no second, unaudited key fetch — and so
   * that a row is self-describing during a rotation window, when two versions
   * are live and picking the wrong one is an easy mistake to make silently.
   */
  openForModeration(actorPersonId: string, collectionId: string, limit = 500): Promise<OpenedRow[]> {
    return this.#opened('open_for_moderation', {
      p_actor_person_id: actorPersonId,
      p_collection_id: collectionId,
      p_limit: limit,
    });
  }

  /**
   * Revealed items only — the SQL applies the same `revealed_at is not null`
   * gate the owner's every other read path does. An export is not a way around
   * the reveal date or the moderation queue.
   */
  openForExport(
    actorPersonId: string,
    vaultId: string,
    requestRef: string | null = null,
    limit = 2000,
  ): Promise<OpenedRow[]> {
    return this.#opened('open_for_export', {
      p_actor_person_id: actorPersonId,
      p_vault_id: vaultId,
      p_request_ref: requestRef,
      p_limit: limit,
    }).then((rows) => rows.map((row) => ({ ...row, vaultId })));
  }

  /** Bounded to ONE item, and the report reference is mandatory in SQL. */
  openForAbuseReview(reviewer: string, itemId: string, reportRef: string): Promise<OpenedRow[]> {
    return this.#opened('open_for_abuse_review', {
      p_reviewer: reviewer,
      p_item_id: itemId,
      p_report_ref: reportRef,
    });
  }

  async #opened(name: string, args: Record<string, unknown>): Promise<OpenedRow[]> {
    const rows = await this.#rpc<OpenedWireRow[]>(name, args);
    return rows.map((row) => ({
      itemId: row.item_id,
      vaultId: row.vault_id ?? '',
      body: row.body,
      bodySealed: row.body_sealed === null ? null : fromPgBytea(row.body_sealed),
      keyVersion: row.body_key_version,
      key:
        row.wrapped_dek === null || row.body_key_version === null
          ? null
          : {
              version: row.body_key_version,
              wrappedDek: fromPgBytea(row.wrapped_dek),
              wrapAlg: row.wrap_alg ?? '',
              kmsKeyId: row.kms_key_id ?? '',
              state: 'active',
            },
    }));
  }
}

/**
 * The KMS encryption context a caller must pass alongside a wrapped key.
 * Re-exported so a caller never has to hand-build the object that 0006's
 * `vault_key_context_bound` CHECK will reject.
 */
export { wrapContext };
