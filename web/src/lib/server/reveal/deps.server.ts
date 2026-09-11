/**
 * The SvelteKit-facing edge of the reveal: turns a request's `platform` into
 * the `ResolveDeps` that `resolve.ts` runs on. This is the only file under
 * `reveal/` that reads configuration, so everything else stays testable with
 * `node --test` and fakes.
 *
 * ── Variables (in addition to `env.ts`'s) ─────────────────────────────────
 *
 *   SUPABASE_SERVICE_ROLE_KEY   SECRET. `service_role.ts` says what confines it.
 *   APP_ENV                     'development' | 'test' | 'staging' | anything
 *                               else is production (keywrapper.ts, fail closed)
 *   DEV_KEY_WRAPPER_ROOT        development only — base64url, 32 bytes
 *   KMS_KEY_ID, KMS_REGION      production; the AWS wrapper is still a stub
 *                               that refuses, which a sealed vault turns into a
 *                               503 rather than a partial reveal.
 *   AV_DEV_FIXTURES             '1' to enable the dev-preview tokens in
 *                               `vite dev`. Never read outside `dev`.
 *
 * R2 credentials come from `serverConfig()`; without them every `photoUrl` is
 * null and a warning is logged once per render — the words are unaffected.
 */

import { dev } from '$app/environment';
import { log } from '$lib/log';
import { selectKeyWrapper, type CryptoEnv } from '../crypto/keywrapper';
import { ConfigError, serverConfig, type PlatformLike } from '../env';
import { presign } from '../media/r2';
import { READ_GRANT_TTL_SECONDS } from '../media/tickets';
import { readPrivate as read, serviceRoleConfigFor } from '../service_role.server';
import type { ResolveDeps } from './resolve';
import { serviceRoleStore } from './store';

function cryptoEnv(platform: PlatformLike | undefined): CryptoEnv {
	return {
		APP_ENV: read(platform, 'APP_ENV'),
		DEV_KEY_WRAPPER_ROOT: read(platform, 'DEV_KEY_WRAPPER_ROOT'),
		KMS_KEY_ID: read(platform, 'KMS_KEY_ID'),
		KMS_REGION: read(platform, 'KMS_REGION')
	};
}

/**
 * The dev-preview fixtures (`dev-preview-birthday`, …) are reachable only in
 * `vite dev` AND with `AV_DEV_FIXTURES=1`. `dev` alone is not enough: a
 * fixture that renders a ceremony for a made-up person on any dev machine is
 * exactly what hides "the real path returns nothing" for a milestone.
 */
export function fixturesEnabled(platform: PlatformLike | undefined): boolean {
	return dev && read(platform, 'AV_DEV_FIXTURES') === '1';
}

/**
 * `null` when this deployment cannot serve a reveal at all (no service-role
 * key, or no session key). The routes turn that into 503, never 404: the link
 * may well be valid.
 */
export function revealDeps(platform: PlatformLike | undefined): ResolveDeps | null {
	const service = serviceRoleConfigFor(platform);
	if (service === null) {
		log('error', 'reveal.unconfigured', { missing: 'SUPABASE_SERVICE_ROLE_KEY' });
		return null;
	}
	let config;
	try {
		config = serverConfig(platform);
	} catch (error) {
		if (!(error instanceof ConfigError)) throw error;
		// Names only, never values: one of these is the root secret.
		log('error', 'reveal.unconfigured', { missing: error.message.split(' ')[1] ?? 'config' });
		return null;
	}
	const env = cryptoEnv(platform);
	let warnedNoMedia = false;

	return {
		sessionKey: config.sessionKey,
		store: serviceRoleStore(service),
		wrapper: () => selectKeyWrapper(env),
		sign: async (key) => {
			if (config.r2 === null) {
				if (!warnedNoMedia) {
					warnedNoMedia = true;
					log('warn', 'reveal.media_unconfigured', {});
				}
				return null;
			}
			return presign(config.r2, { method: 'GET', key, expiresInSeconds: READ_GRANT_TTL_SECONDS });
		}
	};
}
