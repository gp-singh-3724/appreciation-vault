/**
 * The recipient's side of /o, as two decisions with no HTTP in them.
 *
 * Everything under /o is the organizer's surface, and a recipient reaches
 * exactly two things inside it: the claim page, which `r/[token]` links them
 * into, and the reveal link the organizer can stop. Both decisions below were
 * being made in a Svelte template — which is to say, not made at all, because a
 * template decides what RENDERS and a form action is reachable whether or not
 * its button rendered.
 */

/* ------------------------------------------------------------------------- */
/* Stopping a reveal link                                                     */
/* ------------------------------------------------------------------------- */

/**
 * What `?/revokeRecipientLink` is allowed to do.
 *
 * ── WHY A CLAIMED VAULT CHANGES THE ANSWER ──
 *
 * `/v/<vaultToken>` is minted from the `/r/<secret>` resolution
 * (`reveal/resolve.ts`), so the reveal link is not "a link to the ceremony" —
 * it is an iPhone recipient's entire hold on what was written for her. Revoking
 * it after she has claimed takes her mother's words away from her, and
 * `public.revoke_recipient_link` will do exactly that on request: it checks
 * `app.organizes_collection` and nothing else.
 *
 * ── AND WHY IT MUST NOT SIMPLY REFUSE ──
 *
 * The case the collection page's own copy is written for is a link that went to
 * the WRONG person — and hiding the button once anybody claims means the one
 * moment the organizer most needs to stop a link is the one moment they cannot.
 * The database cannot tell a right claim from a wrong one (0010's header says so
 * at length); the organizer can, because they know who the recipient is.
 *
 * So after a claim this is a deliberate act and nothing else: a drive-by POST,
 * a double submit, a stale page are all refused, and the organizer's own
 * confirmed second POST goes through. Before a claim it is unchanged.
 *
 * `claimed: null` is "could not tell" — `collection_claim_status` failed — and
 * it counts as claimed. Failing closed here costs the organizer one extra tap
 * on a rare screen; failing open costs a recipient her messages.
 */
export interface RevokeRequest {
	/** Live (unrevoked) reveal links for the collection, counted server-side. */
	readonly liveCount: number;
	/** Whether the recipient has bound an account. `null` when unknown. */
	readonly claimed: boolean | null;
	/** Whether this POST carried the explicit confirmation. */
	readonly confirmed: boolean;
}

export type RevokeDecision =
	/** Go ahead: revoke every live link. */
	| 'revoke'
	/** There is nothing live to stop. */
	| 'nothing_live'
	/** Claimed (or unknown), and this POST did not say so explicitly. */
	| 'confirm_claimed';

export function decideRevoke(request: RevokeRequest): RevokeDecision {
	if (request.liveCount === 0) return 'nothing_live';
	if (request.claimed === false) return 'revoke';
	return request.confirmed ? 'revoke' : 'confirm_claimed';
}

/**
 * The field the confirmed POST carries. A named constant because the form and
 * the action have to agree, and a typo would read as "refused" forever.
 */
export const REVOKE_CONFIRM_FIELD = 'evenThoughClaimed';
export const REVOKE_CONFIRM_VALUE = 'yes';

/* ------------------------------------------------------------------------- */
/* Arriving at the claim page                                                 */
/* ------------------------------------------------------------------------- */

/**
 * Whether the sign-in in progress is a RECIPIENT's.
 *
 * `requireAccessToken` remembers where the person was going in an httpOnly
 * cookie and sends them to /o/signin, which then says "For the person
 * collecting · Sign in to set one up · You only need an account to organise a
 * collection". For someone who has just read their dead mother's words and
 * tapped "Keep these in the app", every one of those sentences is about
 * somebody else — and /o/signin's own header ("nothing outside /o links to it")
 * stopped being true when `r/[token]` started linking recipients here.
 *
 * The return-to is a path this app wrote itself (`safeReturnTo` already refuses
 * anything that is not under /o), so a prefix match is the whole test. The query
 * string may carry the reveal secret, which is why this never logs and never
 * returns the value.
 */
const CLAIM_PATH = '/o/account/claim';

export function isClaimReturnTo(returnTo: string | null): boolean {
	if (returnTo === null) return false;
	if (returnTo === CLAIM_PATH) return true;
	// `?` is the reveal secret arriving with them; `/` is the vault page a
	// recipient who has already claimed comes back to on a new device.
	return returnTo.startsWith(`${CLAIM_PATH}?`) || returnTo.startsWith(`${CLAIM_PATH}/`);
}
