/**
 * Token → payload, end to end, with every collaborator injected.
 *
 *   open the token          reveal/token.ts    (HMAC, then shape)
 *   read the rows           reveal/store.ts    (service_role, projections)
 *   open the bodies         reveal/open.ts     (envelope, one format)
 *   assemble the view       reveal/source.ts   (the product rules)
 *
 * Three outcomes, and the route must keep them distinct:
 *
 *   `null`               not a link — forged, expired-by-rotation, wrong kind,
 *                        a collection that has not revealed, a mismatched pair.
 *                        Rendered as 404 "this link is not valid", identically
 *                        for every cause (TECH.md §6: not an oracle).
 *   `RevealUnavailable`  a real link the server could not render COMPLETELY.
 *                        Rendered as 503 "not right now", so the recipient
 *                        knows to come back rather than to give up.
 *   a payload            everything the recipient may see, and nothing else.
 */

import type { KeyWrapper } from '../crypto/keywrapper';
import { openBodies } from './open';
import {
	assembleReveal,
	assembleVault,
	RevealUnavailable,
	type PhotoSigner,
	type VaultRecords
} from './source';
import { ServiceRoleError, type RecipientStore } from './store';
import { mintRecipientToken, openRecipientToken, type RecipientTokenKind } from './token';
import type { RevealPayload, VaultPayload } from '$lib/components/reveal/types';

export interface ResolveDeps {
	readonly sessionKey: Uint8Array;
	readonly store: RecipientStore;
	readonly sign: PhotoSigner;
	/** Built on first use; throws when no wrapper can be configured. */
	readonly wrapper: () => KeyWrapper;
}

async function loadRecords(
	deps: ResolveDeps,
	claims: { vaultId: string; personId: string },
	requestRef: string
): Promise<VaultRecords | null> {
	let exportRows;
	try {
		exportRows = await deps.store.openForExport(claims.personId, claims.vaultId, requestRef);
	} catch (error) {
		// 42501: the person does not own the vault. The token is not one.
		if (error instanceof ServiceRoleError && error.isForbidden) return null;
		throw new RevealUnavailable('store_failed');
	}

	let people, items, itemMedia, media;
	try {
		[people, items, itemMedia, media] = await Promise.all([
			deps.store.people(claims.vaultId),
			deps.store.revealedItems(claims.vaultId),
			deps.store.itemMedia(claims.vaultId),
			deps.store.uploadedMedia(claims.vaultId)
		]);
	} catch {
		throw new RevealUnavailable('store_failed');
	}

	const bodies = await openBodies(exportRows, { wrapper: deps.wrapper, vaultId: claims.vaultId });
	return { people, items, itemMedia, media, bodies };
}

export async function resolveReveal(
	token: string,
	deps: ResolveDeps
): Promise<RevealPayload | null> {
	const claims = await openRecipientToken(deps.sessionKey, token, 'reveal');
	if (claims === null || claims.collectionId === null) return null;

	let collection;
	try {
		collection = await deps.store.collection(claims.collectionId);
	} catch {
		throw new RevealUnavailable('store_failed');
	}
	// Checked before any body is opened, so a not-yet-revealed collection never
	// writes a key-access audit row and never touches a key.
	if (collection === null || collection.state !== 'revealed') return null;
	if (
		collection.recipient_vault_id !== claims.vaultId ||
		collection.recipient_person_id !== claims.personId
	) {
		return null;
	}

	const records = await loadRecords(deps, claims, `reveal:${claims.collectionId}`);
	if (records === null) return null;

	// Where the stack settles: the same recipient's vault, under a vault token.
	const vaultToken = await mintRecipientToken(deps.sessionKey, {
		kind: 'vault',
		collectionId: null,
		vaultId: claims.vaultId,
		personId: claims.personId
	});

	return assembleReveal({
		claims,
		collection,
		records,
		sign: deps.sign,
		vaultPath: `/v/${vaultToken}`
	});
}

export async function resolveVault(token: string, deps: ResolveDeps): Promise<VaultPayload | null> {
	const claims = await openRecipientToken(deps.sessionKey, token, 'vault');
	if (claims === null) return null;
	const records = await loadRecords(deps, claims, 'web_vault');
	if (records === null) return null;
	return assembleVault({ claims, records, sign: deps.sign });
}

export type { RecipientTokenKind };
