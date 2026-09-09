# `$lib/server/crypto` — the envelope primitives

Four modules, byte-identical to their canonical copies in `worker/src/crypto/`:

| file | what it is |
| --- | --- |
| `envelope.ts` | AES-256-GCM seal/open of `{what_happened, why_it_mattered}`, AAD-bound to `(vault_id, item_id, key_version)` |
| `keywrapper.ts` | the KMS seam: `KeyWrapper`, the development-only local wrapper, the AWS KMS stub |
| `cache.ts` | bounded LRU with a short TTL, for unwrapped data keys |
| `vault-keys.ts` | ties a key store, a wrapper and the cache together |

`worker/src/crypto/parity.test.ts` reads these files off disk and fails if a byte
differs from the worker copy. Change one, change the other, in the same commit.

## Why nothing here is wired up yet, and why that is correct

`env.ts` in this directory's parent is emphatic that the web app holds the
**anon** key and never the service-role key:

> The service role key bypasses RLS entirely. Putting it in an edge worker that
> serves an unauthenticated link would mean one request-handling mistake stands
> between a stranger and every message in every vault.

Every function in `0006_envelope_encryption.sql` is `service_role`-only. So this
app **cannot reach key material today, by design**, and that is not a gap to
close casually — it is the reason the contributor flow is safe to expose.

The modules are here for the consumer that `TECH.md` §6.2 already names: the
**read-only web vault for iPhone recipients**, which has no local corpus and
therefore has to open bodies server-side. When that is built it must use this
exact envelope format, not a second one, and it will need its own authenticated
surface — a separate route with its own secret, or a call through the worker —
rather than the anon key this app carries now.

## What this does not do

Sealing on the contributor write path. `submit_contribution` runs as `anon` and
writes plaintext `body`; the seal happens afterwards, server-side, through
`vault_key_reseal_batch` / `vault_key_apply_reseal` driven by the worker. That
leaves a window in which a submitted message sits in Postgres in plaintext, and
shortening it is a scheduling question, not a cryptographic one.
