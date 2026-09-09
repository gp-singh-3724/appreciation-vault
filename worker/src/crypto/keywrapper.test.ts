import { describe, expect, it } from 'vitest';
import {
  AwsKmsKeyWrapper,
  KeyWrapperError,
  LocalDevKeyWrapper,
  isProduction,
  selectKeyWrapper,
  wrapContext,
  type CryptoEnv,
} from './keywrapper';

const ROOT = 'ZGV2LXJvb3Qta2V5LTMyLWJ5dGVzLWV4YWN0bHkh'; // 30 chars b64url → 30 bytes
const VAULT = 'bbbbbbbb-0000-0000-0000-00000000b001';

function b64url(bytes: Uint8Array): string {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

const DEV_ENV: CryptoEnv = {
  APP_ENV: 'development',
  DEV_KEY_WRAPPER_ROOT: b64url(new Uint8Array(32).fill(7)),
};

describe('the development wrapper refuses to run in production', () => {
  it('throws when APP_ENV is production', () => {
    expect(() => new LocalDevKeyWrapper({ ...DEV_ENV, APP_ENV: 'production' })).toThrow(
      KeyWrapperError,
    );
    try {
      new LocalDevKeyWrapper({ ...DEV_ENV, APP_ENV: 'production' });
    } catch (error) {
      expect((error as KeyWrapperError).code).toBe('refused_in_production');
    }
  });

  it('FAILS CLOSED: an unset or misspelt APP_ENV is treated as production', () => {
    // The default must be refusal. An APP_ENV typo that silently enabled the dev
    // wrapper is exactly how real vaults end up protected by a .dev.vars value.
    expect(() => new LocalDevKeyWrapper({ ...DEV_ENV, APP_ENV: undefined })).toThrow(
      /refuses to run/,
    );
    expect(() => new LocalDevKeyWrapper({ ...DEV_ENV, APP_ENV: 'Developmnet' })).toThrow(
      /refuses to run/,
    );
    expect(isProduction({})).toBe(true);
    expect(isProduction({ APP_ENV: 'prod' })).toBe(true);
    expect(isProduction({ APP_ENV: 'development' })).toBe(false);
    expect(isProduction({ APP_ENV: 'TEST' })).toBe(false);
  });

  it('refuses a missing or wrong-length root key', () => {
    expect(() => new LocalDevKeyWrapper({ APP_ENV: 'development' })).toThrow(/not set/);
    expect(
      () =>
        new LocalDevKeyWrapper({
          APP_ENV: 'development',
          DEV_KEY_WRAPPER_ROOT: b64url(new Uint8Array(16)),
        }),
    ).toThrow(/32 bytes/);
    expect(ROOT.length).toBeGreaterThan(0);
  });

  it('marks itself as development-only in the type system', () => {
    expect(new LocalDevKeyWrapper(DEV_ENV).isDevelopmentOnly).toBe(true);
    expect(new AwsKmsKeyWrapper('arn:aws:kms:...', 'ap-south-1').isDevelopmentOnly).toBe(false);
  });
});

describe('the development wrapper wraps and unwraps', () => {
  it('round trips a data key', async () => {
    const wrapper = new LocalDevKeyWrapper(DEV_ENV);
    const ctx = wrapContext(VAULT, 1);
    const { dek, wrapped } = await wrapper.generateDek(ctx);
    const copy = Uint8Array.from(dek);
    expect(copy.byteLength).toBe(32);
    expect(await wrapper.unwrap(wrapped, ctx)).toEqual(copy);
  });

  it('never stores the plaintext key in the wrapped blob', async () => {
    const wrapper = new LocalDevKeyWrapper(DEV_ENV);
    const ctx = wrapContext(VAULT, 1);
    const { dek, wrapped } = await wrapper.generateDek(ctx);
    const hay = Array.from(wrapped.wrappedDek).join(',');
    expect(hay).not.toContain(Array.from(dek).join(','));
  });

  it('clears the 0006 vault_key_never_plaintext CHECK by construction', async () => {
    // A raw AES-256 key is 32 bytes; the CHECK rejects anything under 56.
    const wrapper = new LocalDevKeyWrapper(DEV_ENV);
    const { wrapped } = await wrapper.generateDek(wrapContext(VAULT, 1));
    expect(wrapped.wrappedDek.byteLength).toBe(61);
    expect(wrapped.wrappedDek.byteLength).toBeGreaterThanOrEqual(56);
  });

  it('binds the wrapped key to (vault, version): another vault cannot unwrap it', async () => {
    // The KMS encryption context is AAD one level up from the item envelope.
    const wrapper = new LocalDevKeyWrapper(DEV_ENV);
    const { wrapped } = await wrapper.generateDek(wrapContext(VAULT, 1));
    await expect(
      wrapper.unwrap(wrapped, wrapContext('bbbbbbbb-0000-0000-0000-00000000b009', 1)),
    ).rejects.toMatchObject({ code: 'unwrap_failed' });
    await expect(wrapper.unwrap(wrapped, wrapContext(VAULT, 2))).rejects.toMatchObject({
      code: 'unwrap_failed',
    });
  });

  it('cannot unwrap under a different root key', async () => {
    const a = new LocalDevKeyWrapper(DEV_ENV);
    const b = new LocalDevKeyWrapper({
      APP_ENV: 'development',
      DEV_KEY_WRAPPER_ROOT: b64url(new Uint8Array(32).fill(9)),
    });
    const ctx = wrapContext(VAULT, 1);
    const { wrapped } = await a.generateDek(ctx);
    await expect(b.unwrap(wrapped, ctx)).rejects.toMatchObject({ code: 'unwrap_failed' });
  });

  it('rewraps the SAME key bytes — the whole basis of KMS key rotation', async () => {
    const wrapper = new LocalDevKeyWrapper(DEV_ENV);
    const ctx = wrapContext(VAULT, 1);
    const { dek, wrapped } = await wrapper.generateDek(ctx);
    const original = Uint8Array.from(dek);
    const rewrapped = await wrapper.wrap(original, ctx);
    expect(Array.from(rewrapped.wrappedDek)).not.toEqual(Array.from(wrapped.wrappedDek));
    expect(await wrapper.unwrap(rewrapped, ctx)).toEqual(original);
  });

  it('reports an id that is not the key', () => {
    const wrapper = new LocalDevKeyWrapper(DEV_ENV);
    expect(wrapper.id.startsWith('local-dev:')).toBe(true);
    expect(wrapper.id.length).toBeLessThan(24);
  });
});

describe('the AWS wrapper is a typed stub, not a fake', () => {
  const kms = new AwsKmsKeyWrapper('arn:aws:kms:ap-south-1:0:key/abc', 'ap-south-1');

  it('throws rather than returning plausible bytes', async () => {
    await expect(kms.generateDek(wrapContext(VAULT, 1))).rejects.toThrow(/not implemented/);
    await expect(kms.wrap(new Uint8Array(32), wrapContext(VAULT, 1))).rejects.toThrow(
      /kms:Encrypt/,
    );
    await expect(
      kms.unwrap(
        {
          wrappedDek: new Uint8Array(64),
          wrapAlg: 'aws-kms:symmetric-default',
          kmsKeyId: 'x',
          wrapContext: wrapContext(VAULT, 1),
        },
        wrapContext(VAULT, 1),
      ),
    ).rejects.toThrow(/kms:Decrypt/);
  });

  it('names the integration point in the error', async () => {
    await expect(kms.generateDek(wrapContext(VAULT, 1))).rejects.toThrow(
      /kms\.ap-south-1\.amazonaws\.com/,
    );
  });

  it('refuses to construct without a key id and region', () => {
    expect(() => new AwsKmsKeyWrapper('', 'ap-south-1')).toThrow(/required/);
  });
});

describe('selectKeyWrapper', () => {
  it('never falls back to the development wrapper in production', () => {
    const chosen = selectKeyWrapper({
      APP_ENV: 'production',
      KMS_KEY_ID: 'arn:aws:kms:ap-south-1:0:key/abc',
      KMS_REGION: 'ap-south-1',
      // Present and ignored: a leftover dev root must not re-enable the dev path.
      DEV_KEY_WRAPPER_ROOT: b64url(new Uint8Array(32).fill(7)),
    });
    expect(chosen.isDevelopmentOnly).toBe(false);
    expect(chosen).toBeInstanceOf(AwsKmsKeyWrapper);
  });

  it('fails loudly in production when KMS is unconfigured', () => {
    expect(() => selectKeyWrapper({ APP_ENV: 'production' })).toThrow(/required/);
  });

  it('returns the development wrapper in development', () => {
    expect(selectKeyWrapper(DEV_ENV)).toBeInstanceOf(LocalDevKeyWrapper);
  });
});
