/**
 * Runtime configuration for the organizer surface.
 *
 * Files in this directory are colocated helpers, not routes: SvelteKit only
 * treats `+`-prefixed files as route modules, so nothing under `o/_server/`
 * is reachable over HTTP. Everything here is server-only — `$env/dynamic/private`
 * would fail to build if any of it were pulled into a client bundle.
 *
 * TECH.md §6 — the web app never sees the service-role key. The organizer flow
 * runs entirely on the anon key plus the signed-in user's own access token, so
 * every read and write is subject to the RLS of 0002 and the column GRANTs that
 * go with it. If this file ever grows a `SERVICE_ROLE` constant, that is a bug.
 */
import { env } from '$env/dynamic/private';

export interface SupabaseConfig {
	/** e.g. https://xxxx.supabase.co — no trailing slash. */
	readonly url: string;
	/** The anon (publishable) key. Not a secret in the cryptographic sense; still not logged. */
	readonly anonKey: string;
}

/**
 * Null when this deployment has no database. Every caller treats that as a
 * state to explain in plain words rather than as an exception — an organizer is
 * a paying customer, not a developer, and a stack trace is not an answer.
 */
export function readSupabaseConfig(): SupabaseConfig | null {
	const url = env.SUPABASE_URL?.replace(/\/+$/, '');
	const anonKey = env.SUPABASE_ANON_KEY;
	if (!url || !anonKey) return null;
	return { url, anonKey };
}

/**
 * Whether Google Sign-In is offered. `supabase/config.toml` leaves the provider
 * disabled locally so `supabase start` needs no credentials, and offering a
 * button that dead-ends at a GoTrue error page is worse than not offering it.
 * Email magic link is always available and is the fallback TECH.md §2 names.
 */
export function googleEnabled(): boolean {
	return env.SUPABASE_GOOGLE_ENABLED === 'true';
}
