import type { LayoutServerLoad } from './$types';
import { isCollectionId, notFound, requireOrganizer } from '../../../_server/guard';
import { getCollection } from '../../../_server/data';

/**
 * Loads the collection once for every screen under it, and establishes that it
 * belongs to this organizer. RLS already answers that — `collection_select_organizer`
 * uses `app.organizes_collection(id)` — so an id belonging to someone else comes
 * back empty and is answered 404, identically to an id that never existed.
 */
export const load: LayoutServerLoad = async (event) => {
	const { context } = await requireOrganizer(event);
	if (!isCollectionId(event.params.collectionId)) notFound();

	const collection = await getCollection(context, event.params.collectionId);
	if (!collection) notFound();

	return { collection };
};
