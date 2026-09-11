import { fail, redirect, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { requireOrganizer } from '../../../_server/guard';
import { clearPersonId } from '../_session';
import { recoveryRpc } from '../_recovery';
import { claimVault, parsePresented, type ClaimPresented } from '$lib/server/recovery/store';
import { performJoin, previewJoin, type JoinDeps } from '$lib/server/recovery/join';
import { joinResealPort } from '$lib/server/recovery/deps.server';
import { revealSecretFrom } from '$lib/server/reveal/secret';
import { log } from '$lib/log';

/**
 * Claim the vault somebody made for you — "keep these in the app".
 *
 * This is the gap FEATURES.md §3 leaves open and 0010 closes.
 * `create_collection` (0005) creates a `person` with `auth_user_id IS NULL` and
 * a vault they own, because the recipient is usually a surprise and has never
 * heard of this product. Everything the contributors write lands in that vault
 * and the reveal shows it on the web; the Android app — the product — can only
 * sync a vault whose person row is bound to an account. This binds it.
 *
 * ── The proof of possession is the reveal link ──────────────────────────────
 *
 * There is nothing else a person who has never touched the product could
 * hold. So: sign in (a magic link to any mailbox, or Google), arrive here with
 * the reveal secret, and `claim_vault` binds `auth.uid()` to the person row the
 * link names. Once. A second claim on a person row already bound to another
 * account is refused (AV003) — that is what stops a leaked link stealing a
 * vault after the real recipient has it. Before the first claim a leaked link
 * IS claim authority; the organizer's collection page shows who claimed, and
 * can revoke a link that went astray. The full statement of what this does and
 * does not protect against is the header of `0010_vault_claim.sql`.
 *
 * A handover code (AVH-…, minted by the organizer from /o/account/handover)
 * is the spare key for a recipient who lost the link. Same row, same rule.
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  DOOR B — WHAT HAPPENS WHEN THE ACCOUNT ALREADY HOLDS A VAULT
 * ══════════════════════════════════════════════════════════════════════════
 *
 * `claim_vault` moves a whole person row onto an account, and refuses (AV004)
 * when that account already holds content. This used to be the end of the
 * road: the page told the recipient to "sign out, sign in with an address you
 * have not used here before". Because `app.adopt_person`'s emptiness scan
 * counts `collection.organizer_person_id`, `item.author_person_id` and
 * `relationship.person_id`, "already holds content" is true of every organizer
 * and every self-seeder — the owner's first cohort of friends collecting for
 * each other were precisely the people who could never receive.
 *
 * So AV004 is no longer an ending. It is the question: THESE WERE COLLECTED
 * FOR YOU — ADD THEM TO YOUR VAULT? `recovery/join.ts` holds the operation and
 * the whole argument; three things about it belong here, where the buttons are:
 *
 *   1. THE JOIN IS NEVER AUTOMATIC. The AV004 branch runs a preview, which
 *      moves nothing, spends nothing and writes nothing, and renders an offer.
 *      The move happens in a SECOND action that only a deliberate press
 *      reaches. Auto-adopting would serve the leaker in the WhatsApp group
 *      rather than the recipient — see `join.ts`.
 *   2. THE ALTERNATIVE IS DOING NOTHING, and it costs nothing. A preview that
 *      is read and abandoned leaves the link live and unspent.
 *   3. ONE-SHOT SURVIVES. The preview applies `claim_vault`'s rule — claimed
 *      once means EVER adopted per the `recovery_event` trail, not "currently
 *      bound" — so a spent link is refused at the offer, not at the button.
 *
 * ── Where the secret travels, and where it does not ─────────────────────────
 *
 * The reveal page links here with `?token=<secret>`. Through sign-in it rides
 * in the httpOnly return-to cookie (`o/_server/auth.ts`) — never in the
 * sign-in URL, never in GoTrue's `redirect_to`. On this page it is READ FROM
 * THE QUERY BY THE ACTION and never written into the HTML: the form has no
 * hidden field, it posts to the URL it is already on. Nothing here logs it
 * (`$lib/log` refuses a field called `token`), and a success redirects away
 * from this URL so it does not sit under the person's thumb afterwards.
 *
 * THAT RULE SURVIVES DOOR B, and it is why the join offer for a TYPED code
 * asks for the code once more rather than echoing it into a hidden input. A
 * link in the address bar is already in the address bar; a code the person
 * typed is not in the HTML and is not going to be put there. Re-presenting it
 * is also the second deliberate act the offer is required to be.
 *
 * Nothing is shown before the bind: `claim_vault` returns ids, and every read
 * a claimant can then make is RLS on the row that was just bound.
 */
export const load: PageServerLoad = async (event) => {
	await requireOrganizer(event);
	const token = event.url.searchParams.get('token');
	return {
		// Whether a well-shaped secret arrived with the request; never the
		// secret. The page renders one button in that case and a field
		// otherwise.
		arrivedWithLink: token !== null && revealSecretFrom(token) !== null
	};
};

/**
 * What the person presented: the URL's token first (always a reveal secret —
 * it came from the reveal page), the typed field second (a code or a pasted
 * link, classified by `parsePresented`, whose ordering matters).
 */
function presented(url: URL, typed: string): ClaimPresented | null {
	const fromUrl = url.searchParams.get('token');
	if (fromUrl !== null) {
		const secret = revealSecretFrom(fromUrl);
		if (secret !== null) return { kind: 'reveal', secret };
	}
	return parsePresented(typed);
}

/**
 * The reseal port is built per request and only exists so that a SEALED
 * collection can be joined. Today nothing seals on ingest, so it is never
 * reached; on a deployment without a service-role key it is null and a sealed
 * join refuses with nothing moved, which is the correct failure.
 */
function joinDeps(
	event: { platform?: Readonly<App.Platform>; fetch: typeof fetch },
	rpc: JoinDeps['rpc']
): JoinDeps {
	return { rpc, reseal: joinResealPort(event.platform, event.fetch) };
}

/**
 * True when a well-shaped reveal secret is in THIS request's query string.
 *
 * It decides one thing and it is not cosmetic: whether the join offer can be a
 * single button (the secret is already in the URL the form posts to) or has to
 * ask for the link or code once more (it is not, and it is not going into a
 * hidden field — see the header).
 */
function tokenIsInUrl(url: URL): boolean {
	const fromUrl = url.searchParams.get('token');
	return fromUrl !== null && revealSecretFrom(fromUrl) !== null;
}

export const actions: Actions = {
	/**
	 * The claim proper. Ends in one of three places: the vault is yours, the
	 * link is spent, or — the new one — the account already has a vault and
	 * there is something to join into it.
	 */
	default: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();
		const typed = String(form.get('code') ?? '');

		const claim = presented(event.url, typed);
		// Shape only, and a courtesy rather than a check — the database answers
		// identically for a wrong secret, a spent one and a revoked one.
		if (claim === null) return fail(400, { outcome: 'no_such_code' as const });

		const rpc = recoveryRpc(context);
		const result = await claimVault(rpc, claim);

		if (result.outcome === 'adopted') {
			// See `../_session.ts`: the cached person id names the empty row this
			// operation has just released.
			clearPersonId(event);
			log('info', 'vault_claimed', { via: claim.kind });
			/*
			 * Away from the URL that carries the secret — and onto the page that
			 * is about the messages, not about collecting.
			 *
			 * This used to be `/o?claimed=1`: "Collect something for someone",
			 * with a "Start a collection" button and one instruction ("sign in to
			 * the app with the same address") that is false for every iPhone
			 * recipient. At the most loaded moment in the product, the screen that
			 * arrived was written for somebody else. `./vault` is the one that is
			 * true on any phone.
			 */
			redirect(303, '/o/account/claim/vault?kept=1');
		}

		if (result.outcome === 'already_yours') {
			return { outcome: 'already_yours' as const };
		}

		/*
		 * AV004 — THE DEAD END, REPLACED BY A QUESTION.
		 *
		 * Nothing has moved and nothing has been spent: `claim_vault` refused
		 * before `app.adopt_person` wrote anything. So this is the one place the
		 * product may ask, and the preview is read-only precisely so that asking
		 * costs the person nothing if the answer is no.
		 *
		 * A preview that is itself refused falls back to the ordinary refusal
		 * rendering. There is no state in which the page both offers a join and
		 * tells the person to make a second account.
		 */
		if (result.reason === 'account_not_empty') {
			const offer = await previewJoin(joinDeps(event, rpc), claim);
			if (offer.outcome === 'available') {
				log('info', 'vault_join_offered', { via: claim.kind });
				return {
					outcome: 'join_offered' as const,
					itemCount: offer.preview.itemCount,
					/** The typed path has to re-present; the link path already has it in the URL. */
					needsCode: !tokenIsInUrl(event.url)
				};
			}
			if (offer.outcome === 'already_yours') return { outcome: 'already_yours' as const };
			if (offer.outcome === 'nothing_to_join') {
				return fail(400, { outcome: 'nothing_to_join' as const });
			}
			/*
			 * `refused` and `unavailable` are what is left, and both carry a
			 * reason — which is the whole point of `JoinOffer` being a union with
			 * no `joined` in it. A preview cannot have moved anything, so there is
			 * no case here to cast away.
			 */
			log('info', 'vault_join_unavailable', { reason: offer.reason, via: claim.kind });
			return fail(400, { outcome: offer.reason });
		}

		log('info', 'vault_claim_refused', { reason: result.reason, via: claim.kind });
		return fail(400, { outcome: result.reason });
	},

	/**
	 * DOOR B, THE DELIBERATE ACT. Reached only by the button on the offer.
	 *
	 * It re-presents the secret and re-previews inside `performJoin`, so this
	 * action trusts nothing the page sent except the fact that somebody pressed
	 * it. In particular no vault id, no collection id and no item count comes
	 * back up from the form: the destination vault is the AAD of every reseal,
	 * and a form-supplied destination would be a write-into-any-vault primitive
	 * wearing the costume of a hidden field.
	 */
	join: async (event) => {
		const { context } = await requireOrganizer(event);
		const form = await event.request.formData();
		const typed = String(form.get('code') ?? '');

		const claim = presented(event.url, typed);
		if (claim === null) return fail(400, { outcome: 'no_such_code' as const });

		const rpc = recoveryRpc(context);
		const result = await performJoin(joinDeps(event, rpc), claim);

		if (result.outcome === 'joined') {
			// The account keeps the person row and the vault it already had, so
			// unlike a claim there is no released row and nothing cached to clear.
			log('info', 'vault_joined', { via: claim.kind });
			redirect(303, '/o/account/claim/vault?joined=1');
		}

		if (result.outcome === 'already_yours') return { outcome: 'already_yours' as const };
		if (result.outcome === 'nothing_to_join') {
			return fail(400, { outcome: 'nothing_to_join' as const });
		}

		/*
		 * `refused` and `unavailable`, and nothing else — `JoinMoved` has no
		 * `available` in it. `unavailable` in particular means NOTHING MOVED and
		 * the link is still unspent, which is what the page has to be able to say.
		 */
		log('info', 'vault_join_refused', { reason: result.reason, via: claim.kind });
		return fail(400, { outcome: result.reason });
	}
};
