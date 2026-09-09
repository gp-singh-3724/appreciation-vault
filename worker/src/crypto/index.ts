/**
 * Envelope encryption. TECH.md §6, STRATEGY.md §6.
 *
 * ── The honest description of what this buys ───────────────────────────────
 *
 * Item bodies are encrypted at rest under a per-vault data key, which is itself
 * encrypted by a KMS key. A stolen database snapshot is unreadable without KMS.
 *
 * It is NOT end-to-end encryption and nothing here should ever be described as
 * such. STRATEGY.md §6 decided against E2EE for v1 deliberately — durability
 * beats secrecy for a product whose promise is "this will be here when you need
 * it", and FEATURES.md §4.6 makes organizer moderation non-negotiable, which
 * true E2EE would make impossible.
 *
 * So the truthful user-facing claim is **"we do not read your messages"**, not
 * "we cannot". The company holds the KMS key. Three flows deliberately decrypt
 * server-side — moderation, export, abuse review — and each writes an audit row
 * (0006_envelope_encryption.sql §5). Only E2EE buys the second sentence, and
 * writing it before then would be a lie with a date on it.
 *
 * ── What this does not defend ──────────────────────────────────────────────
 *
 * TECH.md §6.3: none of this touches the on-device copy, which is the one that
 * actually gets stolen. That is SQLCipher's job, in the Android app.
 */
export {
  EnvelopeError,
  envelopeAad,
  fromPgBytea,
  importDek,
  openBody,
  sealBody,
  toPgBytea,
  type EnvelopeContext,
  type ItemBody,
} from './envelope';

export {
  AwsKmsKeyWrapper,
  KeyWrapperError,
  LocalDevKeyWrapper,
  isProduction,
  selectKeyWrapper,
  wrapContext,
  type CryptoEnv,
  type GeneratedDek,
  type KeyWrapper,
  type WrapContext,
  type WrappedKey,
} from './keywrapper';

export { DekCache, type KeyCacheOptions, type KeyCacheStats } from './cache';

export {
  VaultKeyError,
  VaultKeyService,
  type VaultKeyRow,
  type VaultKeyServiceOptions,
  type VaultKeyStore,
} from './vault-keys';

export {
  RotationError,
  beginDekRotation,
  finishDekRotation,
  resealPass,
  rotateKmsKey,
  type DekRotationProgress,
  type DekRotationResult,
  type KmsRotationResult,
  type ResealCandidate,
  type RotationStore,
  type VerifySample,
} from './rotation';
