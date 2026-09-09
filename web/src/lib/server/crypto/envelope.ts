/**
 * AES-256-GCM sealing of item bodies. TECH.md §6.
 *
 * ── CANONICAL COPY ─────────────────────────────────────────────────────────
 * This file is duplicated verbatim at web/src/lib/server/crypto/envelope.ts.
 * The two packages are deliberately independent (no npm workspaces, per
 * web/package.json), so there is nowhere to put shared source. `parity.test.ts`
 * reads the other copy off disk and fails if a byte differs, which turns silent
 * drift in the one place drift is unaffordable into a red test.
 * ───────────────────────────────────────────────────────────────────────────
 *
 * WebCrypto only, exactly as web/src/lib/server/crypto.ts already establishes:
 * present in the Cloudflare Workers runtime and in Node 24+, so no dependency
 * and no polyfill.
 *
 * ── The body stays structured ──────────────────────────────────────────────
 *
 * FEATURES.md §3.1 and PROMPTS.md §2 make {what_happened, why_it_mattered} two
 * fields, and 0001_schema.sql enforces that shape on the plaintext column. The
 * envelope keeps it: the sealed plaintext is the JSON object, not a joined
 * string. Flattening to one blob would be invisible until the one-at-a-time
 * reader and the printed book both needed the halves back and could not
 * separate them — at which point every sealed row in production is already
 * wrong and there is no key-independent way to re-split them.
 *
 * ── AAD ────────────────────────────────────────────────────────────────────
 *
 * The additional authenticated data binds the ciphertext to
 * (vault_id, item_id, key_version). It is two lines of code and it converts a
 * whole class of attack — copy a ciphertext into another row, or another
 * vault's row, and read someone else's message under your own item's ACL —
 * into an OperationError from the GCM tag check. Without it, every ciphertext
 * in the database is interchangeable with every other ciphertext sealed under
 * the same DEK.
 *
 * Fields are newline-joined under a fixed prefix and a fixed arity. Neither a
 * UUID nor an integer can contain a newline, so no two distinct contexts can
 * produce the same AAD string.
 */

/** Wire format version. Byte 0 of every sealed body. */
const ENVELOPE_V1 = 0x01;
const NONCE_BYTES = 12;
/** GCM tag length in bits; WebCrypto appends it to the ciphertext. */
const TAG_BITS = 128;
const TAG_BYTES = TAG_BITS / 8;

const AAD_PREFIX = 'av.item.v1';

const encoder = new TextEncoder();
const decoder = new TextDecoder();

/**
 * The structured body, exactly as `public.item.body` holds it in plaintext.
 * The two field names are load-bearing product vocabulary, not a schema detail.
 */
export interface ItemBody {
  readonly what_happened: string;
  readonly why_it_mattered: string;
}

/** Everything the AAD binds. All three must be known to open the ciphertext. */
export interface EnvelopeContext {
  readonly vaultId: string;
  readonly itemId: string;
  readonly keyVersion: number;
}

export type EnvelopeErrorCode =
  | 'bad_body'
  | 'bad_context'
  | 'bad_wire_format'
  | 'decrypt_failed'
  | 'bad_plaintext';

export class EnvelopeError extends Error {
  override readonly name = 'EnvelopeError';
  readonly code: EnvelopeErrorCode;

  // Written out longhand rather than as a TypeScript parameter property, here
  // and in every other error class in this directory: parameter properties are
  // the one piece of TS syntax that is not type-erasure, so they cannot run
  // under Node's native type stripping. These modules are exercised that way
  // against the live stack, and keeping them strip-safe costs one line each.
  constructor(message: string, code: EnvelopeErrorCode) {
    // The message never contains plaintext, ciphertext or key bytes. It is
    // written on the assumption that it will end up in a log line (TECH.md §6).
    super(message);
    this.code = code;
  }
}

/**
 * `crypto.subtle` takes an ArrayBuffer. A Uint8Array that is a view onto a
 * larger pooled buffer would otherwise encrypt the wrong bytes — the same trap
 * web/src/lib/server/crypto.ts documents.
 */
function buf(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return copy.buffer;
}

function assertContext(ctx: EnvelopeContext): void {
  const uuid = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;
  if (!uuid.test(ctx.vaultId)) {
    throw new EnvelopeError('vaultId is not a uuid', 'bad_context');
  }
  if (!uuid.test(ctx.itemId)) {
    throw new EnvelopeError('itemId is not a uuid', 'bad_context');
  }
  if (!Number.isInteger(ctx.keyVersion) || ctx.keyVersion < 1) {
    throw new EnvelopeError('keyVersion must be a positive integer', 'bad_context');
  }
}

/**
 * The AAD string. Lowercased UUIDs so that a context differing only in hex case
 * cannot produce two ciphertexts that will not open each other.
 */
export function envelopeAad(ctx: EnvelopeContext): Uint8Array {
  assertContext(ctx);
  return encoder.encode(
    [
      AAD_PREFIX,
      ctx.vaultId.toLowerCase(),
      ctx.itemId.toLowerCase(),
      String(ctx.keyVersion),
    ].join('\n'),
  );
}

function assertBody(body: ItemBody): void {
  if (typeof body !== 'object' || body === null) {
    throw new EnvelopeError('body must be an object', 'bad_body');
  }
  if (typeof body.what_happened !== 'string' || typeof body.why_it_mattered !== 'string') {
    throw new EnvelopeError(
      'body must be {what_happened: string, why_it_mattered: string}',
      'bad_body',
    );
  }
}

/**
 * Canonical plaintext: the two fields, always in this order, and nothing else.
 * Fixed key order matters because it is what makes a re-seal of an unchanged
 * body byte-identical in plaintext, so a rotation cannot quietly reorder a
 * record and no caller can smuggle extra keys into the envelope.
 */
function canonicalPlaintext(body: ItemBody): Uint8Array {
  return encoder.encode(
    JSON.stringify({
      what_happened: body.what_happened,
      why_it_mattered: body.why_it_mattered,
    }),
  );
}

/**
 * Import 32 raw key bytes as a NON-EXTRACTABLE AES-GCM key.
 *
 * Non-extractable is the point: once this returns, the raw DEK cannot be read
 * back out of the CryptoKey by any code in the process, so a later bug that
 * logs or serialises a cached value cannot leak key material. Callers should
 * drop the raw bytes immediately afterwards — see cache.ts, which never stores
 * them at all.
 */
export async function importDek(raw: Uint8Array): Promise<CryptoKey> {
  if (raw.byteLength !== 32) {
    throw new EnvelopeError(`DEK must be 32 bytes, got ${raw.byteLength}`, 'bad_context');
  }
  return crypto.subtle.importKey('raw', buf(raw), { name: 'AES-GCM' }, false, [
    'encrypt',
    'decrypt',
  ]);
}

/**
 * Seal a structured body. Output is the bytea written to
 * `public.item.body_sealed`:
 *
 *   [0x01][12-byte nonce][ciphertext || 16-byte GCM tag]
 *
 * A fresh random nonce per call. Never a counter: this process has no durable
 * state and a Worker isolate can be cloned, so a counter would repeat — and a
 * repeated (key, nonce) pair in GCM is a total break, not a degradation.
 */
export async function sealBody(
  dek: CryptoKey,
  body: ItemBody,
  ctx: EnvelopeContext,
): Promise<Uint8Array> {
  assertBody(body);
  const aad = envelopeAad(ctx);
  const nonce = crypto.getRandomValues(new Uint8Array(NONCE_BYTES));
  const ct = new Uint8Array(
    await crypto.subtle.encrypt(
      { name: 'AES-GCM', iv: buf(nonce), additionalData: buf(aad), tagLength: TAG_BITS },
      dek,
      buf(canonicalPlaintext(body)),
    ),
  );

  const out = new Uint8Array(1 + NONCE_BYTES + ct.byteLength);
  out[0] = ENVELOPE_V1;
  out.set(nonce, 1);
  out.set(ct, 1 + NONCE_BYTES);
  return out;
}

/**
 * Open a sealed body.
 *
 * Throws `EnvelopeError('decrypt_failed')` if the tag does not verify — which
 * is what a row-swapped ciphertext produces, and is the whole return on the AAD
 * investment. It is deliberately the SAME error for a wrong key, a wrong
 * vault_id, a wrong item_id, a wrong key_version and a flipped bit: telling
 * those apart would be an oracle, and there is nothing a caller can usefully do
 * differently with the distinction.
 */
export async function openBody(
  dek: CryptoKey,
  sealed: Uint8Array,
  ctx: EnvelopeContext,
): Promise<ItemBody> {
  if (sealed.byteLength < 1 + NONCE_BYTES + TAG_BYTES) {
    throw new EnvelopeError('sealed body is too short to be an envelope', 'bad_wire_format');
  }
  if (sealed[0] !== ENVELOPE_V1) {
    throw new EnvelopeError(`unknown envelope version ${String(sealed[0])}`, 'bad_wire_format');
  }
  const aad = envelopeAad(ctx);
  const nonce = sealed.subarray(1, 1 + NONCE_BYTES);
  const ct = sealed.subarray(1 + NONCE_BYTES);

  let plain: ArrayBuffer;
  try {
    plain = await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: buf(nonce), additionalData: buf(aad), tagLength: TAG_BITS },
      dek,
      buf(ct),
    );
  } catch {
    throw new EnvelopeError(
      'authenticated decryption failed: wrong key, or the ciphertext does not belong to this (vault_id, item_id, key_version)',
      'decrypt_failed',
    );
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(decoder.decode(new Uint8Array(plain))) as unknown;
  } catch {
    // Reached only if something authenticated under our own key was not our own
    // plaintext — i.e. a bug in the sealer, not an attack.
    throw new EnvelopeError('decrypted plaintext is not JSON', 'bad_plaintext');
  }
  if (
    typeof parsed !== 'object' ||
    parsed === null ||
    typeof (parsed as ItemBody).what_happened !== 'string' ||
    typeof (parsed as ItemBody).why_it_mattered !== 'string'
  ) {
    throw new EnvelopeError(
      'decrypted plaintext is not a {what_happened, why_it_mattered} body',
      'bad_plaintext',
    );
  }
  const body = parsed as ItemBody;
  return { what_happened: body.what_happened, why_it_mattered: body.why_it_mattered };
}

/** Postgres `bytea` on the wire from PostgREST is `\x`-prefixed hex. */
export function fromPgBytea(value: string): Uint8Array {
  const hex = value.startsWith('\\x') ? value.slice(2) : value;
  if (hex.length % 2 !== 0 || (hex.length > 0 && !/^[0-9a-fA-F]+$/.test(hex))) {
    throw new EnvelopeError('not a postgres bytea hex string', 'bad_wire_format');
  }
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i += 1) {
    out[i] = Number.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export function toPgBytea(bytes: Uint8Array): string {
  let hex = '';
  for (const byte of bytes) hex += byte.toString(16).padStart(2, '0');
  return `\\x${hex}`;
}
