# Contract: Door A + Door B (claim-join)

Proposed by the web/product agent, reviewed and amended by the orchestrator, 2026-09-11.
Written at the repo root deliberately: no agent in the identity workflow owns this path, so
either side can read it without a collision. **If the migration that lands differs from this,
the migration wins** — this is a proposal plus one non-negotiable amendment.

## Door A
- `public.my_past_recipients()` → person_id, display_name, timezone, locale, vault_id,
  last_reveal_local_date, collection_count. **No parameters of any kind.** Scoped hard to
  `collection.organizer_person_id = app.current_person_id()`. authenticated only.
- `public.create_collection(..., p_recipient_person_id uuid default null)`.
  null → today's behaviour. non-null → re-verify inside the function that a collection exists
  with this organizer AND this recipient, else 42501. Reuse the person's existing vault; insert
  no person, no vault. `p_recipient_name` ignored in that branch — never silently rename a third
  party's person row. Re-state GRANT/REVOKE for the new signature.

## Door B
- `public.claim_join_preview(p_reveal_token)` → {ok, reason, item_count, collection_id,
  from_vault_id, to_vault_id, sealed_count}. Read-only: no rows moved, no `claimed_at`, no
  recovery_event. Applies the SAME one-shot rule as claim_vault (AV003 if EVER adopted per the
  recovery_event audit trail) so a preview is never shown for a spent link.
- `public.claim_join(p_reveal_token, p_resealed jsonb default '[]')` — the consented move, one
  transaction: re-verify link + one-shot, move the collection's vault-scoped rows, write ONE
  `recovery_event` manifest of kind `collection_joined` (collection, from_vault, to_vault, item
  ids, per-item key_version), set `claimed_at`.
  Do NOT bypass `app.touch()`: the moved rows take a DESTINATION-vault stamp, which is precisely
  what makes Android's ordinary delta pull deliver them with no client change.
- Result strings: `joined`, `already_yours`, `nothing_to_join`. **AV004 must NOT be raised by
  claim_join** — an account that already has a vault is the entire point of it.

## The reseal — the hard part, and the amendment

Envelope AAD binds `(vault_id, item_id, key_version)`, so a sealed body **cannot** be moved by an
`UPDATE` of `vault_id`; every moved body would fail its GCM tag check. So `claim_join` must
REFUSE to move any item with `body_sealed is not null` unless `p_resealed` carries a ciphertext
for it, sealed under the DESTINATION vault's ACTIVE key with AAD `(to_vault_id, item_id,
new key_version)`. Guard it exactly like `vault_key_apply_reseal`: wrong key_version → 55006; an
item with `body_sealed` and no entry → **abort the whole join**. Never a half-move.

### AMENDMENT — `claim_join_bodies` must not be reachable from a browser

The proposal has `claim_join_bodies(p_reveal_token)` returning `wrapped_dek`, `wrap_alg` and
`kms_key_id` alongside the bodies, "callable by the authenticated would-be joiner".

**Not as `authenticated`.** In this stack `authenticated` is any holder of a user JWT, including
one held by a browser. Granting it there puts wrapped key material one fetch away from client
JavaScript, in a product whose entire claim is that the server does not hand out what it cannot
read. The web tier is the only tier with the KMS unwrap path (`web/src/lib/server/crypto/`), and
that tier runs server-side where it can hold the service role.

So: **`claim_join_bodies` is service_role only** — `revoke ... from public, anon, authenticated`.
The SvelteKit server action verifies the caller's authority (they hold a valid, unspent reveal
token and are signed in), then calls it with the service role, reseals, and calls `claim_join`.
Audit into `key_access_log` exactly as the other `open_for_*` paths do, recording the acting
person, not just the role.

If that makes the server action harder to write, that is the correct trade. Key material
reachable from a browser is not.

## Honest note, from the web agent and worth keeping

Today this is all dry: nothing in web or worker seals on ingest, so every gift-vault item is
plaintext `body` and `sealed_count` is 0 in practice. It still has to be built correctly now,
because the day the reseal pass turns on is the day a silent half-move would destroy a vault.
