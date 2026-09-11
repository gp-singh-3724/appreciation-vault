/**
 * Where the service-role key is read. One reader, two consumers: the
 * recipient's reveal / web vault (`reveal/deps.server.ts`) and the post-write
 * media commit (`media/commit.server.ts`). `env.ts`'s `serverConfig()` does not
 * expose it, and must not; see `service_role.ts` for what confines it.
 *
 * Same two sources and same order as `env.ts`: `platform.env` for Workers
 * secrets in production, `$env/dynamic/private` for `.dev.vars` and process env
 * under `vite dev`.
 */

import { env as privateEnv } from '$env/dynamic/private';
import type { PlatformLike } from './env';
import type { ServiceRoleConfig } from './service_role';

export function readPrivate(platform: PlatformLike | undefined, name: string): string | undefined {
	const fromPlatform = platform?.env?.[name];
	if (typeof fromPlatform === 'string' && fromPlatform.length > 0) return fromPlatform;
	const fromProcess = (privateEnv as Record<string, string | undefined>)[name];
	if (typeof fromProcess === 'string' && fromProcess.length > 0) return fromProcess;
	return undefined;
}

/** `null` when this deployment has no service-role key. Callers say so loudly. */
export function serviceRoleConfigFor(platform: PlatformLike | undefined): ServiceRoleConfig | null {
	const supabaseUrl = readPrivate(platform, 'SUPABASE_URL');
	const serviceRoleKey = readPrivate(platform, 'SUPABASE_SERVICE_ROLE_KEY');
	if (!supabaseUrl || !serviceRoleKey) return null;
	return { supabaseUrl: supabaseUrl.replace(/\/+$/, ''), serviceRoleKey };
}
