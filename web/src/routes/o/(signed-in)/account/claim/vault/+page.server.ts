import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../../_server/guard';
import { select } from '../../../../_server/rest';
import { recoveryRpc } from '../../_recovery';
import { readFactors } from '$lib/server/recovery/store';
import { ConfigError, serverConfig } from '$lib/server/env';
import { mintRecipientToken } from '$lib/server/reveal/token';
import { log } from '$lib/log';

/**
 * Where a claimed vault is actually HELD by the account.
 *
 * ── The hole this fills ─────────────────────────────────────────────────────
 *
 * Until this page existed, an iPhone recipient's entire hold on her mother's
 * words was the `/r/<secret>` link somebody sent her months earlier: the vault
 * token for `/v/` is minted by the reveal's own resolution, so losing that one
 * WhatsApp message lost the reader, and the organizer could revoke it. Claiming
 * the vault onto an account changed nothing she could see — the claim redirected
 * to /o, a screen titled "Collect something for someone" whose one instruction
 * ("sign in to the app with the same address") is false for every iPhone.
 *
 * So this is the door the account opens: signed in, on any device, forever, with
 * no bearer URL involved. The `/v/` token is minted HERE from the session —
 * `mintRecipientToken` produces exactly the token the reveal hands out, and
 * `/v/[vaultToken]` re-verifies every claim in it against the database on every
 * open (`open_for_export` refuses a person who does not own the vault), so
 * minting it from a verified session is not a new privilege. It is the same
 * capability, reachable by the person rather than only by whoever holds a link.
 *
 * ── What this page does NOT do ──────────────────────────────────────────────
 *
 * It does not revoke, replace or mention revoking the link the recipient was
 * sent. Reveal links and vault tokens never expire on purpose (TECH.md §6 and
 * `reveal/token.ts`): "a link that quietly stopped working would be this
 * product's one unforgivable failure wearing a different hat." The fix for "the
 * link is the only copy" is a second door, not a shorter-lived first one.
 *
 * It holds no per-person placement controls either — Android owns those in v1.
 */
export const load: PageServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);

	const factors = await readFactors(recoveryRpc(context));
	const vaultId = factors.outcome === 'ok' ? factors.factors.vaultId : null;
	const personId = factors.outcome === 'ok' ? factors.factors.personId : null;

	/*
	 * Is there anything in there to read on the web? `/v/` serves revealed items
	 * only, so a vault whose collection has not reached its day — and an
	 * organizer's own empty vault, which is what a bare /o account is — would
	 * open a reader with nothing in it. A boolean, read with `limit=1` under the
	 * caller's own RLS exactly as the account page reads `body_sealed`. NOT a
	 * count: DESIGN.md §13, and a number here would be the score the product
	 * refuses to keep.
	 *
	 * Filtered on THIS vault and not only on `revealed_at`: `item_select_organizer`
	 * (0002) also lets an organizer read items of collections they organise, which
	 * live in somebody else's vault — so the unfiltered query would answer "yes,
	 * there is something to read" about a vault that is not theirs.
	 */
	let anythingRevealed: boolean | null = null;
	if (vaultId !== null) {
		try {
			const revealed = await select<{ id: string }>(
				context,
				'item',
				`select=id&vault_id=eq.${vaultId}&revealed_at=not.is.null&limit=1`,
				'vault.revealed'
			);
			anythingRevealed = revealed.length > 0;
		} catch {
			// Logged with a status and a code by rest.ts, never with a body. "Could
			// not tell" still offers the reader: a missing sentence is survivable,
			// a missing door on this page is the whole point of it.
			anythingRevealed = null;
		}
	}

	/*
	 * Minted per request, never stored, never logged. It is rendered into the
	 * page as an href under /o's no-store, no-referrer, noindex headers
	 * (`o/+layout.server.ts`) — the same treatment the organizer's own link
	 * secret gets on /o/c/[id]/share.
	 */
	let vaultPath: string | null = null;
	/*
	 * WHY THERE IS NO LINK, WHEN THERE IS NO LINK.
	 *
	 * These two are not the same sentence and must never be told as one. A vault
	 * is created for the RECIPIENT person (0005 §create_collection), so an
	 * ordinary organizer — who reaches this page from the unconditional "Open
	 * your messages" button on /o/account — simply has no vault, and telling
	 * them "we cannot make that link on this deployment right now" invents a
	 * fault that does not exist and then reassures them about a link they were
	 * never sent. The export endpoint already says the true thing in this state
	 * ("There is no vault on this account yet", account/export/+server.ts).
	 *
	 *   'none'        — no vault on this account. Nothing is wrong.
	 *   'unavailable' — AV_SESSION_KEY is missing, so the token cannot be signed.
	 *                   That one IS a deployment fault, and only that one says so.
	 */
	let reason: 'none' | 'unavailable' | null = null;
	if (vaultId === null || personId === null) {
		reason = 'none';
	} else {
		try {
			const config = serverConfig(event.platform);
			const token = await mintRecipientToken(config.sessionKey, {
				kind: 'vault',
				collectionId: null,
				vaultId,
				personId
			});
			vaultPath = `/v/${token}`;
		} catch (error) {
			if (!(error instanceof ConfigError)) throw error;
			// Names only — one of these is a secret. The page then says what is
			// true: the words are safe, this one way in is not available.
			log('error', 'vault_link_unconfigured', { missing: error.message.split(' ')[1] ?? 'config' });
			vaultPath = null;
			reason = 'unavailable';
		}
	}

	return {
		vaultPath,
		/** Why not, when `vaultPath` is null. `null` when there is a link. */
		reason,
		anythingRevealed,
		/** Set by the claim redirect, so this page can be the thing that arrives. */
		justKept: event.url.searchParams.get('kept') === '1'
	};
};
