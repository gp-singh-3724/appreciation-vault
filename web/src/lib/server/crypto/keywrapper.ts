/**
 * The KMS seam. TECH.md §6: "per-vault data key, wrapped by a KMS key."
 *
 * ── CANONICAL COPY ─────────────────────────────────────────────────────────
 * Duplicated verbatim at web/src/lib/server/crypto/keywrapper.ts; parity.test.ts
 * fails if they diverge. See the header of envelope.ts.
 * ───────────────────────────────────────────────────────────────────────────
 *
 * There is exactly one interface, `KeyWrapper`, and two implementations:
 *
 *   LocalDevKeyWrapper   DEVELOPMENT ONLY. Wraps with AES-256-GCM under a root
 *                        key sitting in an environment variable. It REFUSES TO
 *                        CONSTRUCT when APP_ENV says production, so the failure
 *                        mode is a crash at boot rather than a fleet of vaults
 *                        quietly protected by a value in a .dev.vars file.
 *
 *   AwsKmsKeyWrapper     The real one. NOT IMPLEMENTED — there is no AWS
 *                        account and no CMK, so every method throws. It is a
 *                        typed stub behind the real interface rather than a
 *                        fake that returns plausible bytes: a fake here would
 *                        make the whole test suite green while proving nothing,
 *                        and would be discovered in production.
 *
 * The wrapped DEK never leaves this seam in plaintext form and the plaintext
 * DEK is never persisted anywhere (0006_envelope_encryption.sql §1).
 */

/**
 * KMS encryption context. This is AAD one level up from the item envelope: AWS
 * KMS authenticates it on both Encrypt and Decrypt, so a wrapped DEK lifted
 * from one vault's row and pasted into another's fails to unwrap for the same
 * reason a row-swapped ciphertext fails to open.
 *
 * `0006_envelope_encryption.sql` re-checks this shape in a CHECK constraint, so
 * the binding is a database invariant and not merely a convention here.
 */
export interface WrapContext {
  readonly app: 'appreciation-vault';
  readonly vault_id: string;
  readonly key_version: string;
}

export function wrapContext(vaultId: string, keyVersion: number): WrapContext {
  return {
    app: 'appreciation-vault',
    vault_id: vaultId.toLowerCase(),
    key_version: String(keyVersion),
  };
}

/** Exactly the columns of `app.vault_key` that describe a wrapping. */
export interface WrappedKey {
  readonly wrappedDek: Uint8Array;
  /** `<provider>:<algorithm>`, mirrored into `app.vault_key.wrap_alg`. */
  readonly wrapAlg: string;
  /** The CMK that produced `wrappedDek`. Changes on KMS key rotation. */
  readonly kmsKeyId: string;
  readonly wrapContext: WrapContext;
}

export interface GeneratedDek {
  /**
   * The raw 32 bytes. Live for as long as it takes to import them as a
   * non-extractable CryptoKey, and never written anywhere.
   */
  readonly dek: Uint8Array;
  readonly wrapped: WrappedKey;
}

export interface KeyWrapper {
  /** Stable identifier for logs. Never contains key material. */
  readonly id: string;
  readonly alg: string;
  /** True only for implementations that must never see production data. */
  readonly isDevelopmentOnly: boolean;

  /** KMS `GenerateDataKey`: a fresh DEK, returned both plain and wrapped. */
  generateDek(context: WrapContext): Promise<GeneratedDek>;
  /** KMS `Encrypt`: re-wrap an existing DEK. This is KMS key rotation. */
  wrap(dek: Uint8Array, context: WrapContext): Promise<WrappedKey>;
  /** KMS `Decrypt`. The one call on the read path, and the reason for cache.ts. */
  unwrap(wrapped: WrappedKey, context: WrapContext): Promise<Uint8Array>;
}

export type KeyWrapperErrorCode =
  | 'not_configured'
  | 'refused_in_production'
  | 'unwrap_failed'
  | 'bad_context';

export class KeyWrapperError extends Error {
  override readonly name = 'KeyWrapperError';
  readonly code: KeyWrapperErrorCode;

  constructor(message: string, code: KeyWrapperErrorCode) {
    super(message);
    this.code = code;
  }
}

/* ── environment ───────────────────────────────────────────────────────────
 * Declared here rather than in worker/src/env.ts so that this module is
 * self-contained and identical in both packages.
 */

export interface CryptoEnv {
  /** 'production' | 'staging' | 'development' | 'test'. Anything else is treated as production. */
  readonly APP_ENV?: string;
  /** DEVELOPMENT ONLY. base64url of 32 random bytes. Never set this in production. */
  readonly DEV_KEY_WRAPPER_ROOT?: string;
  /** ARN or key id of the CMK. Required in production. */
  readonly KMS_KEY_ID?: string;
  readonly KMS_REGION?: string;
}

/**
 * Fail closed. An unset or misspelt APP_ENV is treated as production, so the
 * development wrapper refuses rather than silently activating — the safe
 * default for the variable that decides whether real messages get real keys.
 */
export function isProduction(env: CryptoEnv): boolean {
  const value = (env.APP_ENV ?? '').trim().toLowerCase();
  return value !== 'development' && value !== 'test' && value !== 'staging';
}

/* ── base64url, self-contained ─────────────────────────────────────────── */

function b64urlDecode(value: string): Uint8Array {
  const normalised = value.replace(/-/g, '+').replace(/_/g, '/');
  const padded = normalised + '='.repeat((4 - (normalised.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function view(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return copy.buffer;
}

/**
 * Canonical serialisation of the encryption context, used as AES-GCM AAD by the
 * development wrapper and as the KMS EncryptionContext map by the real one.
 * Sorted keys so two structurally-equal contexts always produce the same bytes.
 */
function contextAad(context: WrapContext): Uint8Array {
  if (context.app !== 'appreciation-vault' || !context.vault_id || !context.key_version) {
    throw new KeyWrapperError('incomplete wrap context', 'bad_context');
  }
  const entries = Object.entries(context as unknown as Record<string, string>).sort(([a], [b]) =>
    a < b ? -1 : a > b ? 1 : 0,
  );
  return new TextEncoder().encode(
    `av.wrap.v1\n${entries.map(([k, v]) => `${k}=${v}`).join('\n')}`,
  );
}

/* ── development wrapper ───────────────────────────────────────────────── */

const DEV_ALG = 'local-dev:aes-256-gcm';
const DEV_NONCE_BYTES = 12;

/**
 * ⚠️  DEVELOPMENT ONLY. NOT A KMS. ⚠️
 *
 * There is no hardware boundary, no separate trust domain, no per-call
 * authorisation and no audit trail: the "KMS key" is a 32-byte value in an
 * environment variable, in the same process as the data it protects. Against
 * the threat this is meant to defend — a stolen database snapshot — it is only
 * as good as the secret store holding that variable, and it is worth exactly
 * nothing against anyone who can read the worker's environment.
 *
 * It exists so that the whole envelope path — provision, seal, open, both
 * rotations — is executable and testable on a laptop with no AWS account, which
 * is the difference between crypto that has been run and crypto that has been
 * read.
 *
 * Constructing it when APP_ENV is production throws. That check is here, at the
 * constructor, rather than at the call site, so there is no way to reach a
 * `wrap()` in production by forgetting a guard somewhere else.
 */
export class LocalDevKeyWrapper implements KeyWrapper {
  readonly id: string;
  readonly alg = DEV_ALG;
  readonly isDevelopmentOnly = true;
  readonly #root: Promise<CryptoKey>;

  constructor(env: CryptoEnv) {
    if (isProduction(env)) {
      throw new KeyWrapperError(
        'LocalDevKeyWrapper refuses to run: APP_ENV is not development/test/staging. ' +
          'Configure a real KMS wrapper (KMS_KEY_ID, KMS_REGION) instead.',
        'refused_in_production',
      );
    }
    const raw = (env.DEV_KEY_WRAPPER_ROOT ?? '').trim();
    if (raw.length === 0) {
      throw new KeyWrapperError(
        'DEV_KEY_WRAPPER_ROOT is not set (expected base64url of 32 random bytes)',
        'not_configured',
      );
    }
    let bytes: Uint8Array;
    try {
      bytes = b64urlDecode(raw);
    } catch {
      throw new KeyWrapperError('DEV_KEY_WRAPPER_ROOT is not base64url', 'not_configured');
    }
    if (bytes.byteLength !== 32) {
      throw new KeyWrapperError(
        `DEV_KEY_WRAPPER_ROOT must decode to 32 bytes, got ${bytes.byteLength}`,
        'not_configured',
      );
    }
    // A stable, non-reversible handle so two log lines about the same dev root
    // can be joined, without the log line carrying anything replayable.
    this.id = `local-dev:${raw.slice(0, 6)}`;
    this.#root = crypto.subtle.importKey('raw', view(bytes), { name: 'AES-GCM' }, false, [
      'encrypt',
      'decrypt',
    ]);
    bytes.fill(0);
  }

  async generateDek(context: WrapContext): Promise<GeneratedDek> {
    const dek = crypto.getRandomValues(new Uint8Array(32));
    return { dek, wrapped: await this.wrap(dek, context) };
  }

  async wrap(dek: Uint8Array, context: WrapContext): Promise<WrappedKey> {
    if (dek.byteLength !== 32) {
      throw new KeyWrapperError(`DEK must be 32 bytes, got ${dek.byteLength}`, 'bad_context');
    }
    const key = await this.#root;
    const nonce = crypto.getRandomValues(new Uint8Array(DEV_NONCE_BYTES));
    const ct = new Uint8Array(
      await crypto.subtle.encrypt(
        { name: 'AES-GCM', iv: view(nonce), additionalData: view(contextAad(context)) },
        key,
        view(dek),
      ),
    );
    // [0x01][12-byte nonce][32-byte ct || 16-byte tag] = 61 bytes, which clears
    // the `vault_key_never_plaintext` CHECK (>= 56) in 0006 by construction.
    const out = new Uint8Array(1 + DEV_NONCE_BYTES + ct.byteLength);
    out[0] = 0x01;
    out.set(nonce, 1);
    out.set(ct, 1 + DEV_NONCE_BYTES);
    return {
      wrappedDek: out,
      wrapAlg: DEV_ALG,
      kmsKeyId: this.id,
      wrapContext: context,
    };
  }

  async unwrap(wrapped: WrappedKey, context: WrapContext): Promise<Uint8Array> {
    if (wrapped.wrapAlg !== DEV_ALG) {
      throw new KeyWrapperError(
        `LocalDevKeyWrapper cannot unwrap ${wrapped.wrapAlg}`,
        'unwrap_failed',
      );
    }
    const blob = wrapped.wrappedDek;
    if (blob.byteLength < 1 + DEV_NONCE_BYTES + 16 || blob[0] !== 0x01) {
      throw new KeyWrapperError('malformed dev-wrapped key', 'unwrap_failed');
    }
    const key = await this.#root;
    try {
      const plain = await crypto.subtle.decrypt(
        {
          name: 'AES-GCM',
          iv: view(blob.subarray(1, 1 + DEV_NONCE_BYTES)),
          additionalData: view(contextAad(context)),
        },
        key,
        view(blob.subarray(1 + DEV_NONCE_BYTES)),
      );
      return new Uint8Array(plain);
    } catch {
      throw new KeyWrapperError(
        'unwrap failed: wrong root key, or this wrapped DEK belongs to a different (vault, version)',
        'unwrap_failed',
      );
    }
  }
}

/* ── the real wrapper: a typed stub, on purpose ────────────────────────── */

/**
 * AWS KMS. NOT IMPLEMENTED.
 *
 * There is no AWS account, no CMK and no way to obtain either here, so this
 * throws rather than pretending. Every method names the exact API call it owes,
 * and the shapes above are already the shapes those calls need, so the
 * integration is a body swap and not a redesign:
 *
 *   generateDek → kms:GenerateDataKey
 *       { KeyId, KeySpec: 'AES_256', EncryptionContext: context }
 *       → { Plaintext (32 bytes), CiphertextBlob } ; Plaintext is imported as a
 *         non-extractable CryptoKey immediately and never stored.
 *
 *   wrap       → kms:Encrypt
 *       { KeyId, Plaintext: dek, EncryptionContext: context } → { CiphertextBlob }
 *       This is ROTATION ONE (KMS key rotation): unwrap with the old CMK, wrap
 *       the SAME 32 bytes with the new one, call public.vault_key_rewrap().
 *
 *   unwrap     → kms:Decrypt
 *       { CiphertextBlob, EncryptionContext: context, KeyId }
 *       KMS authenticates EncryptionContext, so a blob from another vault fails
 *       here rather than returning a wrong-but-plausible key.
 *
 * Three deployment decisions this stub does NOT get to defer, recorded so they
 * are not rediscovered at integration time:
 *
 *  1. Credentials. The Workers runtime has no AWS SDK and no instance role, so
 *     this needs SigV4 signed with WebCrypto HMAC-SHA256 against
 *     `kms.<region>.amazonaws.com`, using a scoped access key in a Worker
 *     secret. Weigh that against Cloudflare's own KMS-equivalent before
 *     building it — the region choice below may make the question moot.
 *  2. Region. TECH.md §7 puts the users in India and the rest of the world; a
 *     CMK in ap-south-1 (Mumbai) means every unwrap is a cross-ocean round trip
 *     for half of them. That is what cache.ts is for, and it is also an
 *     argument for a multi-region key.
 *  3. Availability. KMS on the read path is a hard dependency for reads
 *     (TECH.md C3, "durability is the product promise"). The cache bounds the
 *     blast radius of a KMS outage to cold vaults; it does not remove it.
 */
export class AwsKmsKeyWrapper implements KeyWrapper {
  readonly alg = 'aws-kms:symmetric-default';
  readonly isDevelopmentOnly = false;
  readonly id: string;

  readonly #keyId: string;
  readonly #region: string;

  constructor(keyId: string, region: string) {
    if (!keyId || !region) {
      throw new KeyWrapperError('KMS_KEY_ID and KMS_REGION are required', 'not_configured');
    }
    this.#keyId = keyId;
    this.#region = region;
    this.id = keyId;
  }

  /**
   * Rejects rather than throwing synchronously. The interface promises a
   * Promise, and a method that sometimes throws before returning one is a
   * different failure mode for every caller — `await` catches one and a bare
   * `.catch()` does not catch the other.
   */
  private refuse(call: string): never {
    throw new KeyWrapperError(
      `AwsKmsKeyWrapper.${call} is not implemented: no KMS credentials exist in this repository. ` +
        `Implement SigV4 against kms.${this.#region}.amazonaws.com for CMK ${this.#keyId}.`,
      'not_configured',
    );
  }

  async generateDek(_context: WrapContext): Promise<GeneratedDek> {
    this.refuse('generateDek (kms:GenerateDataKey)');
  }

  async wrap(_dek: Uint8Array, _context: WrapContext): Promise<WrappedKey> {
    this.refuse('wrap (kms:Encrypt)');
  }

  async unwrap(_wrapped: WrappedKey, _context: WrapContext): Promise<Uint8Array> {
    this.refuse('unwrap (kms:Decrypt)');
  }
}

/**
 * The only place either implementation is chosen.
 *
 * In production this returns the KMS wrapper, whose methods currently throw —
 * which is the correct behaviour for a product that has no KMS yet. It must not
 * fall back to the development wrapper, because a fallback is precisely how
 * production ends up encrypted under a value from a .dev.vars file.
 */
export function selectKeyWrapper(env: CryptoEnv): KeyWrapper {
  if (isProduction(env)) {
    return new AwsKmsKeyWrapper(env.KMS_KEY_ID ?? '', env.KMS_REGION ?? '');
  }
  return new LocalDevKeyWrapper(env);
}
