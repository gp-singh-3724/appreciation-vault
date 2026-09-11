/**
 * Promoting a `media_object` from `pending` to `uploaded`, once the words it
 * belongs to are written.
 *
 * ── The order of events, and why the commit comes last ────────────────────
 *
 *   1. the bytes land in R2 (direct PUT, or through the Worker)
 *   2. the server verifies them and mints a signed DESCRIPTOR carrying
 *      { key, mime, size, sha256 }                         tickets.ts / verify.ts
 *   3. `submit_contribution(p_media := [{r2_key, mime, byte_size}])` inserts
 *      the item and a `media_object` row in state `pending`     0003
 *   4. THIS MODULE: `media_commit(media_id, content_hash, byte_size)` records
 *      the hash and moves the row to `uploaded`
 *
 * Step 3 cannot do step 4 itself: `submit_contribution` runs as `anon` and the
 * `media_object` constraint `media_uploaded_has_bytes` (0001) requires a
 * content hash it is never given — deliberately, since an anon caller's hash
 * would be a claim. The hash in the descriptor was computed by the server, so
 * the commit runs as service_role after the write.
 *
 * ── The contract, as it shipped in 0008 §6 ────────────────────────────────
 *
 * Schema `app` is not on the Data API (supabase/config.toml, and 0007 for why),
 * so this calls the `public` function, with the `p_`-prefixed parameters every
 * function in this schema uses:
 *
 *   public.media_commit(p_media_id uuid, p_content_hash bytea, p_byte_size bigint)
 *
 * It is authorized by WHO CALLS, not by what they carry: EXECUTE is granted to
 * `service_role` alone, and the function also checks the transaction role, so
 * the contributor (anon, even holding their receipt) and the vault owner are
 * both refused with 42501. There is deliberately NO receipt-bearing overload —
 * a receipt would let the uploader assert their own hash, which is the one
 * thing the hash exists to prevent — and supabase/tests/04 TEST 15a fails if
 * one ever appears. So this call carries exactly the three arguments above and
 * never a receipt secret: PostgREST matches a function by its parameter NAMES,
 * and a fourth argument would turn every commit into PGRST202. The test file
 * beside this one pins that shape on the wire.
 *
 * `submit_contribution` returns the ITEM id, not the media id, so the media row
 * is found by its `r2_key` — unique in 0001, and known to nobody but the server
 * that minted it. On a deployment where 0008 has not been applied PostgREST
 * answers PGRST202; that is logged at error level and the photo stays
 * `pending`. The words are already written, so the contributor's submit is
 * never failed for it — a photo that needs a second pass is recoverable, a
 * message that was refused after the fact is not.
 *
 * Framework-free: exercised by `node --test` with the two collaborators faked.
 */

import { log } from '$lib/log';
import {
	readRows,
	serviceRpc,
	ServiceRoleError,
	type ServiceRoleConfig
} from '../service_role';

export interface MediaCommitRequest {
	/** `media_object.r2_key`, from the opened descriptor. */
	readonly r2Key: string;
	/** Lowercase hex sha256, from the opened descriptor. */
	readonly contentHashHex: string;
	readonly byteSize: number;
}

export type MediaCommitOutcome =
	| { readonly status: 'committed'; readonly mediaId: string }
	/** No row for that key — `submit_contribution` did not insert it. */
	| { readonly status: 'not_found' }
	/** The database area's function is not on this deployment yet. */
	| { readonly status: 'function_missing' }
	| { readonly status: 'failed'; readonly code: string };

/** The two things the commit needs from the database, so tests can fake them. */
export interface MediaCommitPort {
	mediaIdForKey(r2Key: string): Promise<string | null>;
	commit(mediaId: string, contentHashHex: string, byteSize: number): Promise<void>;
}

export type MediaCommitter = (request: MediaCommitRequest) => Promise<MediaCommitOutcome>;

const SHA256_HEX = /^[0-9a-f]{64}$/;

export function mediaCommitter(port: MediaCommitPort): MediaCommitter {
	return async (request) => {
		if (!SHA256_HEX.test(request.contentHashHex)) {
			throw new Error('media commit: content hash must be 64 lowercase hex characters');
		}
		if (!Number.isInteger(request.byteSize) || request.byteSize <= 0) {
			throw new Error('media commit: byte size must be a positive integer');
		}

		let mediaId: string | null;
		try {
			mediaId = await port.mediaIdForKey(request.r2Key);
		} catch (error) {
			return { status: 'failed', code: error instanceof ServiceRoleError ? error.code : 'lookup' };
		}
		if (mediaId === null) return { status: 'not_found' };

		try {
			await port.commit(mediaId, request.contentHashHex, request.byteSize);
		} catch (error) {
			if (error instanceof ServiceRoleError && error.isMissingFunction) {
				return { status: 'function_missing' };
			}
			return { status: 'failed', code: error instanceof ServiceRoleError ? error.code : 'commit' };
		}
		return { status: 'committed', mediaId };
	};
}

/** The production port: one projection read, one RPC, both as service_role. */
export function serviceRolePort(
	config: ServiceRoleConfig,
	fetchImpl: typeof fetch = fetch
): MediaCommitPort {
	return {
		async mediaIdForKey(r2Key) {
			const rows = await readRows<{ id: string }>(
				config,
				'media_object',
				['id'],
				{ r2_key: `eq.${r2Key}` },
				{ limit: 1 },
				fetchImpl
			);
			return rows[0]?.id ?? null;
		},
		async commit(mediaId, contentHashHex, byteSize) {
			await serviceRpc(
				config,
				'media_commit',
				{
					p_media_id: mediaId,
					// PostgREST accepts Postgres' own hex form for bytea input.
					p_content_hash: `\\x${contentHashHex}`,
					p_byte_size: byteSize
				},
				fetchImpl
			);
		}
	};
}

/**
 * Run a commit and log its outcome as codes. Never throws: the words are
 * already written by the time this runs, and nothing here may un-succeed them.
 */
export async function commitAfterSubmit(
	committer: MediaCommitter | null,
	request: MediaCommitRequest
): Promise<MediaCommitOutcome> {
	if (committer === null) {
		// No service-role key on this deployment: the photo stays pending and
		// somebody has to know.
		log('error', 'media_commit_unconfigured', {});
		return { status: 'failed', code: 'unconfigured' };
	}
	let outcome: MediaCommitOutcome;
	try {
		outcome = await committer(request);
	} catch (error) {
		outcome = { status: 'failed', code: error instanceof Error ? error.name : 'unknown' };
	}
	switch (outcome.status) {
		case 'committed':
			log('info', 'media_committed', { byte_size: request.byteSize });
			break;
		case 'function_missing':
			log('error', 'media_commit_missing', { rpc: 'media_commit' });
			break;
		case 'not_found':
			log('error', 'media_commit_no_row', {});
			break;
		case 'failed':
			log('error', 'media_commit_failed', { code: outcome.code });
			break;
	}
	return outcome;
}
