<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import MessageCard from '$lib/components/organizer/MessageCard.svelte';
	import { waitingSentence } from '$lib/components/organizer/words';
	import { isUndecided } from '$lib/components/organizer/moderation';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	const collection = $derived(data.collection);

	/*
	 * DESIGN.md §8: "one message at a time. Never a scrolling wall; a wall of
	 * praise reads as noise and invites dismissal." That rule is about the
	 * RECIPIENT's reader, and this is not it — the organizer's job is to work
	 * through everything, so a list is right here. What carries over is the
	 * card: each message is read as the object it will be, in the serif at
	 * message size, rather than as a row in a table.
	 */
	/*
	 * `auto_held` belongs on this side of the line, not under "Already decided".
	 * Only `approved` is ever revealed, so an auto_held message the organizer was
	 * told they had handled would silently never arrive — and auto_held is
	 * precisely the message a machine flagged for a human to look at.
	 */
	const pending = $derived(data.messages.filter((m) => isUndecided(m.moderationState)));
	const decided = $derived(data.messages.filter((m) => !isUndecided(m.moderationState)));

	/*
	 * THE DAY DOES NOT END THE ORGANIZER'S JOB — it ends it for the messages that
	 * went out (0008 §3 gates on the ITEM's revealed_at, and
	 * t_item_reveal_late_approval delivers a late approval the moment it is made).
	 * So a revealed card is read-only and everything still pending stays
	 * decidable, after 09:00 as before it.
	 */
	const dayHasCome = $derived(data.dayHasCome);
	const stillToRead = $derived(pending.length > 0);
</script>

<svelte:head>
	<title>{m.organizer_review_reading_what_came_in_appreciation()}</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: `Back to ${collection.recipientName}` }}
	eyebrow={dayHasCome ? 'After the day' : 'Yours to read first'}
	title={dayHasCome ? 'Still yours to read' : `Before ${collection.recipientName} sees them`}
	lede={dayHasCome
		? `${collection.recipientName} has everything you had kept. Anything still here missed the first moment — it is not lost, and reading it now still sends it.`
		: `You read everything first. Anyone with the link could have written this, so the last check that nothing unkind reaches ${collection.recipientName} is you.`}
>
	{#if form?.problem === 'already_revealed'}
		<Note tone="marked">
			The day arrived while you had this open, so that one is {collection.recipientName}'s now and
			is no longer yours to change. Anything still waiting below is.
		</Note>
	{:else if form?.problem}
		<Note tone="marked">{m.organizer_review_that_did_not_go_through()}</Note>
	{/if}

	{#if data.messages.length === 0}
		<Card>
			{#if dayHasCome}
				<Note>
					Everything you kept has gone to {collection.recipientName}. Nothing is waiting here.
				</Note>
				<Note tone="quiet">
					They are {collection.recipientName}'s now — to keep, to archive, or to remove. Not
					yours to change any more.
				</Note>
			{:else}
				<Note>{m.organizer_review_nothing_has_come_in_yet()}</Note>
				<Note tone="quiet">
					{m.organizer_review_there_is_nothing_to_do()}
				</Note>
			{/if}
		</Card>
		{#if !dayHasCome}
			<Button variant="quiet" href="/o/c/{collection.id}/progress" wide>{m.organizer_review_ask_again()}</Button>
		{/if}
	{:else}
		{#if stillToRead}
			<Note>{waitingSentence(pending.length)}</Note>
			{#if dayHasCome}
				<Note tone="quiet">
					{m.organizer_review_reading_one_now_still_sends()}
				</Note>
			{/if}
		{/if}

		<div class="queue">
			{#each pending as message (message.id)}
				<MessageCard
					{message}
					recipientName={collection.recipientName}
					recipientTimezone={collection.recipientTimezone}
					decidable={!message.revealed}
				/>
			{/each}
		</div>

		{#if decided.length > 0}
			<!--
				After the day this list is what was NOT sent: an approved message is
				delivered the moment it is approved and then belongs to the recipient,
				so RLS stops returning it (0008 §3). Calling that "all of them" would
				be the screen claiming the rejected pile was the collection.
			-->
			<h2>
				{dayHasCome ? 'The ones you did not send' : stillToRead ? 'Already decided' : 'All of them'}
			</h2>
			<div class="queue">
				{#each decided as message (message.id)}
					<MessageCard
						{message}
						recipientName={collection.recipientName}
						recipientTimezone={collection.recipientTimezone}
						decidable={!message.revealed}
					/>
				{/each}
			</div>
		{/if}
	{/if}

	{#if !dayHasCome}
		<Note tone="quiet">
			You do not have to finish. If the day comes round with messages still unread, whatever you
			have kept goes through and {collection.recipientName}'s birthday happens anyway. The rest
			are not lost — read them afterwards and they go then.
		</Note>

		{#if collection.state === 'collecting'}
			<form method="POST" action="?/close">
				<Button variant="plain" type="submit">{m.organizer_review_close_it_to_new_messages()}</Button>
			</form>
		{:else if collection.state === 'moderating'}
			<form method="POST" action="?/reopen">
				<Button variant="plain" type="submit">{m.organizer_review_let_people_write_again()}</Button>
			</form>
		{/if}
	{/if}
</Screen>

<style>
	.queue {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-lg);
	}

	h2 {
		margin: 0;
		font-family: var(--av-type-eyebrow-family);
		font-size: var(--av-type-eyebrow-size);
		line-height: var(--av-type-eyebrow-line-height);
		font-weight: var(--av-type-eyebrow-weight);
		letter-spacing: var(--av-type-eyebrow-tracking);
		text-transform: uppercase;
		color: var(--av-colour-ink-dim);
	}
</style>
