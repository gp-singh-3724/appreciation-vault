/**
 * "No content in payment metadata or backup filenames."
 *
 * Razorpay `notes`, Razorpay `receipt` and Paddle `custom_data` are all
 * free-form and all end up in places outside our control: a provider dashboard,
 * a settlement report, a chargeback packet, a support agent's screen, a bank
 * statement descriptor. Every one of those is a place a recipient's name or an
 * occasion should never appear — a surprise 40th is a secret from exactly one
 * person, and a refund conversation is not where it should surface.
 *
 * The rule is therefore not "be careful what you put in notes." It is: the only
 * thing that may leave for a provider is an opaque identifier, and a function
 * checks it. The check is cheap; the failure is unrecoverable and invisible.
 */

export class PaymentMetadataError extends Error {
	override readonly name = 'PaymentMetadataError';
}

/** The complete set of keys either adapter may attach. Adding one is a deliberate act. */
const ALLOWED_KEYS = new Set(['collection_id']);

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function assertCollectionId(value: string): string {
	// A UUID is an identifier, not content: it names a row and reveals nothing
	// about who or what is in it. Anything that is not shaped like one is
	// refused, which also stops a caller smuggling a label through this field.
	if (!UUID.test(value)) throw new PaymentMetadataError('collection id is not a uuid');
	return value.toLowerCase();
}

/**
 * The metadata object every adapter sends, built in exactly one place.
 *
 * Returned as `Record<string, string>` because both providers require string
 * values in these fields.
 */
export function paymentMetadata(collectionId: string): Record<string, string> {
	return { collection_id: assertCollectionId(collectionId) };
}

/**
 * The outbound guard. Called by both adapters immediately before the request
 * body is serialised, so no future edit can add a field without tripping it.
 */
export function assertNoContentInMetadata(metadata: Record<string, unknown>): void {
	for (const [key, value] of Object.entries(metadata)) {
		if (!ALLOWED_KEYS.has(key)) {
			throw new PaymentMetadataError(`metadata key not allowed: ${key}`);
		}
		if (typeof value !== 'string') {
			throw new PaymentMetadataError(`metadata value for ${key} is not a string`);
		}
		if (key === 'collection_id') assertCollectionId(value);
	}
}

/**
 * The `receipt` field Razorpay shows in its dashboard, and the closest thing to
 * a statement descriptor this integration controls. Capped at 40 characters by
 * Razorpay; a bare UUID is 36, which is the whole point of using one.
 */
export function receiptFor(collectionId: string): string {
	return assertCollectionId(collectionId);
}
