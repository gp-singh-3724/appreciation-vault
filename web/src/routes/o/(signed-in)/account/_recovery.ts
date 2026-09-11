/**
 * The wiring between the organizer's PostgREST context and the recovery module.
 *
 * A colocated helper, not a route: SvelteKit only treats `+`-prefixed files as
 * route modules, and `+page.server.ts` rejects exports it does not recognise —
 * so this cannot live in one.
 *
 * Every call runs as the signed-in organizer, on the anon key plus their own
 * access token, so RLS and the GRANTs in `supabase/migrations/0010_vault_claim.sql`
 * are the enforcement. The service-role key never comes near this surface
 * (TECH.md §6, and the note at the top of `o/_server/config.ts`).
 */
import { rpc, type RestContext } from '../../_server/rest';
import type { RecoveryRpc } from '$lib/server/recovery/store';

export function recoveryRpc(context: RestContext): RecoveryRpc {
	return <T>(name: string, args: Record<string, unknown>, operation: string) =>
		rpc<T>(context, name, args, operation);
}
