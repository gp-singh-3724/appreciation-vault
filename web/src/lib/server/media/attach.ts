/**
 * The form path's attachment: what the hidden `media` field on /c/<token> is
 * allowed to become before it reaches `p_media`.
 *
 * It is a signed DESCRIPTOR (`tickets.ts`), minted by /c/<token>/media from the
 * bytes the Worker stored, and nothing else is accepted. Before this, the field
 * carried a client-written `{ r2_key, mime, byte_size }` and the form action
 * passed it straight into `submit_contribution` — so a contributor could name
 * any key in the bucket as their own photo and, later, read it back. Now the
 * three values come out of the signature, and the sha256 beside them is what
 * `media_commit` records.
 *
 * Every failure resolves to "no photo", never to a refused message: a
 * descriptor that will not open is dropped and the words go through (DESIGN.md
 * §10 — the card must be complete without its photo). A photo that goes missing
 * is visible and recoverable; a message refused over one is neither.
 *
 * Framework-free: exercised by `node --test`.
 */

import type { ServerConfig } from '../env';
import type { MediaArgs } from '../schemas';
import { openMediaDescriptor } from './tickets';

export interface Attachment {
	readonly args: MediaArgs;
	readonly contentHashHex: string;
}

/**
 * `null` when the field is absent, empty, or not a descriptor this server
 * signed for THIS collection. `dropped` says which, as a code for the log line.
 */
export async function attachmentFromForm(
	config: ServerConfig,
	raw: FormDataEntryValue | null,
	collectionId: string
): Promise<{ attachment: Attachment | null; dropped: 'absent' | 'invalid' | null }> {
	if (typeof raw !== 'string' || raw.length === 0) return { attachment: null, dropped: 'absent' };
	// A descriptor is `<base64url>.<base64url>`; a JSON object — the old shape,
	// or anything hand-made — never is, and never reaches the HMAC check.
	if (raw.length > 2048 || !/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/.test(raw)) {
		return { attachment: null, dropped: 'invalid' };
	}
	try {
		const opened = await openMediaDescriptor(config, raw, collectionId);
		return {
			attachment: { args: opened.args, contentHashHex: opened.contentHashHex },
			dropped: null
		};
	} catch {
		return { attachment: null, dropped: 'invalid' };
	}
}
