/**
 * One place that turns a request into "this organizer, talking to the database
 * as themselves". Every guarded load and action starts here.
 */
import { error, redirect, type RequestEvent } from '@sveltejs/kit';
import { readPersonId, requireAccessToken, writePersonId } from './auth';
import { readSupabaseConfig } from './config';
import { resolvePersonId, type RestContext } from './data';

export interface Organizer {
	readonly context: RestContext;
	readonly personId: string;
}

export async function requireOrganizer(event: RequestEvent): Promise<Organizer> {
	const config = readSupabaseConfig();
	// No database configured: /o/signin renders the explanation from the layout
	// rather than this surface throwing a stack trace at a paying customer.
	if (!config) redirect(303, '/o/signin');
	const accessToken = await requireAccessToken(event, config);
	const context: RestContext = { config, accessToken, fetch: event.fetch };

	let personId = readPersonId(event.cookies);
	if (!personId) {
		personId = await resolvePersonId(context);
		if (!personId) {
			// Signed in, but the bootstrap in /o/auth/callback never completed.
			// Sending them back through it is the repair, not an error page.
			redirect(303, '/o/signin?again=1');
		}
		writePersonId(event.cookies, personId, event.url.protocol === 'https:');
	}

	return { context, personId };
}

/**
 * A collection id is a uuid or it is not one. Anything else must not reach
 * PostgREST as a filter value.
 */
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function isCollectionId(value: string): boolean {
	return UUID.test(value);
}

/**
 * A collection id that is not this organizer's must be indistinguishable from
 * one that does not exist. RLS already returns nothing for it; this keeps the
 * response identical too, so the URL space is not a probe for other people's
 * collections.
 */
export function notFound(): never {
	error(404, 'No such collection.');
}
