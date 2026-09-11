/**
 * What the reveal reads from Postgres, and how.
 *
 * Every read runs as service_role through `$lib/server/service_role.ts` and
 * obeys its rules: RPC names from a closed union, table reads as projections
 * that never name a content column. The one call that returns message bodies
 * is `open_for_export()` (0006), which:
 *
 *   - refuses unless `p_actor_person_id` OWNS `p_vault_id` — the token's claims
 *     are verified by the database, not trusted;
 *   - returns only `revealed_at is not null` — the clock's gate, so an
 *     unrevealed birthday message cannot leave the database through this path;
 *   - writes an `app.key_access_audit` row with `p_request_ref`, so every open
 *     of a vault is accountable afterwards.
 *
 * Nothing here logs an id that is not a collection id, and nothing logs a body.
 */

import { readRows, serviceRpc, ServiceRoleError, type ServiceRoleConfig } from '../service_role';
import type { ExportRow } from './open';
import type { CollectionRow, ItemMediaRow, ItemRow, MediaObjectRow, PersonRow } from './source';

/** What `resolve_recipient_link` (0010 §5) answers for a live reveal link. Ids only. */
export interface RecipientLinkRow {
	readonly link_id: string;
	readonly kind: 'reveal' | 'handover';
	readonly collection_id: string;
	readonly person_id: string;
	readonly vault_id: string;
	/** True once the recipient has bound an account: the claim is done. */
	readonly person_claimed: boolean;
}

export interface RecipientStore {
	/**
	 * The reveal secret → ids. Throws ServiceRoleError with `isForbidden` for
	 * anything that is not a live reveal link (missing, revoked, expired, a
	 * handover code) — one answer, so the caller renders one 404.
	 */
	resolveRecipientLink(secret: string): Promise<RecipientLinkRow>;
	collection(collectionId: string): Promise<CollectionRow | null>;
	people(vaultId: string): Promise<PersonRow[]>;
	revealedItems(vaultId: string): Promise<ItemRow[]>;
	itemMedia(vaultId: string): Promise<ItemMediaRow[]>;
	uploadedMedia(vaultId: string): Promise<MediaObjectRow[]>;
	/** `open_for_export(actor, vault, ref, limit)`. Throws ServiceRoleError on refusal. */
	openForExport(personId: string, vaultId: string, requestRef: string): Promise<ExportRow[]>;
}

/** The item projection. Bodies come from `open_for_export`, never from here. */
const ITEM_COLUMNS = [
	'id',
	'author_person_id',
	'body_lang',
	'collection_id',
	'created_at',
	'event_date',
	'event_date_precision',
	'visibility',
	'moderation_state',
	'revealed_at'
] as const;

const COLLECTION_COLUMNS = [
	'id',
	'state',
	'occasion',
	'reveal_local_date',
	'recipient_person_id',
	'recipient_vault_id'
] as const;

export function serviceRoleStore(
	config: ServiceRoleConfig,
	fetchImpl: typeof fetch = fetch
): RecipientStore {
	return {
		async resolveRecipientLink(secret) {
			const row = await serviceRpc(
				config,
				'resolve_recipient_link',
				{ p_secret: secret },
				fetchImpl
			);
			const link = row as Partial<RecipientLinkRow> | null;
			if (
				typeof link !== 'object' ||
				link === null ||
				typeof link.link_id !== 'string' ||
				typeof link.collection_id !== 'string' ||
				typeof link.person_id !== 'string' ||
				typeof link.vault_id !== 'string' ||
				(link.kind !== 'reveal' && link.kind !== 'handover')
			) {
				throw new ServiceRoleError('rpc.resolve_recipient_link', 200, 'unparseable');
			}
			return {
				link_id: link.link_id,
				kind: link.kind,
				collection_id: link.collection_id,
				person_id: link.person_id,
				vault_id: link.vault_id,
				person_claimed: link.person_claimed === true
			};
		},

		async collection(collectionId) {
			const rows = await readRows<CollectionRow>(
				config,
				'collection',
				COLLECTION_COLUMNS,
				{ id: `eq.${collectionId}` },
				{ limit: 1 },
				fetchImpl
			);
			return rows[0] ?? null;
		},

		async people(vaultId) {
			const rows = await serviceRpc(config, 'sync_people', { p_vault_id: vaultId }, fetchImpl);
			if (!Array.isArray(rows)) return [];
			return rows
				.filter(
					(row): row is PersonRow =>
						typeof row === 'object' &&
						row !== null &&
						typeof (row as PersonRow).id === 'string' &&
						typeof (row as PersonRow).display_name === 'string'
				)
				.map((row) => ({
					id: row.id,
					display_name: row.display_name,
					locale: typeof row.locale === 'string' ? row.locale : null
				}));
		},

		revealedItems(vaultId) {
			return readRows<ItemRow>(
				config,
				'item',
				ITEM_COLUMNS,
				{ vault_id: `eq.${vaultId}`, revealed_at: 'not.is.null' },
				{ order: 'created_at.asc,id.asc' },
				fetchImpl
			);
		},

		itemMedia(vaultId) {
			return readRows<ItemMediaRow>(
				config,
				'item_media',
				['item_id', 'media_id', 'ordinal'],
				{ vault_id: `eq.${vaultId}` },
				{},
				fetchImpl
			);
		},

		uploadedMedia(vaultId) {
			return readRows<MediaObjectRow>(
				config,
				'media_object',
				['id', 'r2_key', 'state'],
				{ vault_id: `eq.${vaultId}`, state: 'eq.uploaded' },
				{},
				fetchImpl
			);
		},

		async openForExport(personId, vaultId, requestRef) {
			const rows = await serviceRpc(
				config,
				'open_for_export',
				{
					p_actor_person_id: personId,
					p_vault_id: vaultId,
					p_request_ref: requestRef,
					p_limit: 5000
				},
				fetchImpl
			);
			return Array.isArray(rows) ? (rows as ExportRow[]) : [];
		}
	};
}

export { ServiceRoleError };
