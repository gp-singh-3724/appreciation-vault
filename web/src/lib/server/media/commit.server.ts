/**
 * The production `MediaCommitter`, built from a request's `platform`. `null`
 * when there is no service-role key — `commitAfterSubmit` logs that as an
 * error and leaves the photo `pending`, and the words are unaffected.
 */

import type { PlatformLike } from '../env';
import { serviceRoleConfigFor } from '../service_role.server';
import { mediaCommitter, serviceRolePort, type MediaCommitter } from './commit';

export function mediaCommitterFor(platform: PlatformLike | undefined): MediaCommitter | null {
	const config = serviceRoleConfigFor(platform);
	return config === null ? null : mediaCommitter(serviceRolePort(config));
}
