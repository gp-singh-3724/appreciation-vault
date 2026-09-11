/**
 * Where a collection sits on the way to its reveal.
 *
 * The product is free. Booking asks nothing of the organizer beyond having
 * something worth sending: once at least one message is approved, the reveal
 * can be booked, and once booked `app.execute_reveal()` fires it on the day
 * whether or not anyone is looking (TECH.md §7.1).
 */
export type BookingStage =
	/** Nothing approved yet — there is no reveal worth booking until there is. */
	| 'not_yet'
	/** Something is approved; the organizer can book the day. */
	| 'ready'
	/** Booked. The reveal is the clock's now. */
	| 'scheduled'
	/** Done. */
	| 'revealed';

export function bookingStage(input: { state: string; hasApprovedMessages: boolean }): BookingStage {
	if (input.state === 'revealed') return 'revealed';
	if (input.state === 'scheduled') return 'scheduled';
	return input.hasApprovedMessages ? 'ready' : 'not_yet';
}
