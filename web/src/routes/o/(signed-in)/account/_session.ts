/**
 * Forgetting the cached person id.
 *
 * `requireOrganizer` caches `person.id` in a cookie so that every load does not
 * cost a round trip, and it trusts that cookie without re-reading the row —
 * which is correct, because a person id normally never changes for an account.
 *
 * Adoption is the one operation in the product that breaks that assumption. It
 * moves the account onto a DIFFERENT person row and deletes the empty one the
 * sign-in created, so the cached id names a row that no longer exists. Every
 * subsequent load would then filter on an id that matches nothing, and the
 * person who has just recovered their vault would be shown an empty one — the
 * single worst possible moment for that particular illusion.
 *
 * Clearing it sends the next request through `resolvePersonId`, which asks the
 * database which vault this account owns and gets the right answer.
 *
 * ── On the duplicated cookie name ───────────────────────────────────────────
 *
 * `o/_server/auth.ts` owns these names and keeps them private; it exports
 * `writePersonId` and `readPersonId` but no "forget just this one" (nothing
 * needed it until now). `clearSession` is not a substitute — it signs the
 * person out, and being signed out one second after recovering a vault is a
 * bad enough experience to be worth this one duplicated string.
 *
 * If auth.ts ever grows a `clearPersonId`, delete this file and use it.
 */
import type { RequestEvent } from '@sveltejs/kit';

/** Must match PERSON and COOKIE_PATH in `o/_server/auth.ts`. */
const PERSON_COOKIE = 'av_o_pid';
const COOKIE_PATH = '/o';

export function clearPersonId(event: RequestEvent): void {
	event.cookies.delete(PERSON_COOKIE, { path: COOKIE_PATH });
}
