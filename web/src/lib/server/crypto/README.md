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

## Where it is wired up, and what confines it

`env.ts` in this directory's parent is emphatic that the contributor flow holds
the **anon** key and never the service-role key:

> The service role key bypasses RLS entirely. Putting it in an edge worker that
> serves an unauthenticated link would mean one request-handling mistake stands
> between a stranger and every message in every vault.

That is still true of `serverConfig()`, and of everything under `/c` and
`/api/contribute`. The consumer `TECH.md` §6.2 names — the **read-only web vault
for iPhone recipients**, and the reveal it opens from — now exists at
`$lib/server/reveal/*`, and it is the authenticated surface this file said it
would need: a signed recipient capability (`reveal/token.ts`), rows through
`open_for_export()` as `service_role` (`reveal/store.ts`, over
`$lib/server/service_role.ts`, which restricts RPC names to a closed union and
refuses any table projection naming a content column), and bodies opened
server-side through `envelope.ts` and `vault-keys.ts` — this exact format, not a
second one (`reveal/open.ts`).

A row that will not open — no live key, a wrong AAD, a KMS wrapper that is still
the stub — refuses the whole render as "not right now". It never renders a reveal
one card short (`reveal/source.ts`, rule 3).

## What this does not do

Sealing on the contributor write path. `submit_contribution` runs as `anon` and
writes plaintext `body`; the seal happens afterwards, server-side, through
`vault_key_reseal_batch` / `vault_key_apply_reseal` driven by the worker. That
leaves a window in which a submitted message sits in Postgres in plaintext, and
shortening it is a scheduling question, not a cryptographic one.
