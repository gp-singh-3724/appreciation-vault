import type { LayoutServerLoad } from './$types';
import { requireOrganizer } from '../_server/guard';

/**
 * Everything inside this route group requires a signed-in organizer. /o/signin,
 * /o/auth/callback and /o/signout sit outside it, which is why the guard can be
 * unconditional here instead of a per-route `if`.
 */
export const load: LayoutServerLoad = async (event) => {
	const { personId } = await requireOrganizer(event);
	return { personId };
};
