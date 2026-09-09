# `supabase/functions/` — deliberately empty

No Edge Function was added for envelope encryption, and this file records why so
the next person does not have to rediscover it.

## What would have gone here

An audited decrypt service, or a rotation runner, in Deno.

## Why it did not

**It would have been a third copy of the same crypto.** `envelope.ts`,
`keywrapper.ts`, `cache.ts` and `vault-keys.ts` already exist twice — once in
`worker/src/crypto/` and once in `web/src/lib/server/crypto/` — because the two
npm packages are deliberately independent. That duplication is held byte-exact
by `worker/src/crypto/parity.test.ts`. A Deno copy would make it three, in a
third runtime, and the format that must never drift is precisely the one where
drift is silent: two envelope implementations that disagree by one byte produce
a vault that will not open, discovered by its owner.

**The worker already has the right identity and the right shape.** Every 0006
function is `service_role`-only. The worker holds the service-role key
(`worker/src/env.ts`), already drives `app.scheduled_jobs`, and re-encrypting a
vault is a batch job with a wall-clock budget — which is what
`worker/src/crypto/rotation.ts` is written to be, resumable pass by pass.

**Nothing here could have been executed.** `supabase functions serve` pulls the
edge-runtime container image, and disk on this machine is tight. Code that
cannot be run is code that has been read, not verified, and the rest of this
milestone is verified by execution.

## If an Edge Function is ever the right answer

The likely trigger is the read-only web vault (`TECH.md` §6.2): it needs a
server-side open, and the SvelteKit app must keep holding only the anon key. At
that point the choice is between a Worker route and a function here. If it lands
here, extract the shared crypto to `supabase/functions/_shared/crypto/` and add
those files to the `SHARED` list in `parity.test.ts` in the same commit — the
guard is worth more than the tidiness.
