<script lang="ts">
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
</script>

<svelte:head>
	<title>Reading what came in · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: `Back to ${collection.recipientName}` }}
	eyebrow={data.decidable ? 'Yours to read first' : 'Already sent'}
	title={data.decidable ? `Before ${collection.recipientName} sees them` : 'What was sent'}
	lede={data.decidable
		? `You read everything first. Anyone with the link could have written this, so the last check that nothing unkind reaches ${collection.recipientName} is you.`
		: `${collection.recipientName} has these now — to keep, to archive, or to remove. Not yours to change any more.`}
>
	{#if form?.problem === 'already_revealed'}
		<Note tone="marked">
			The day arrived while you had this open, so this is finished. Everything you had already
			kept has gone through.
		</Note>
	{:else if form?.problem}
		<Note tone="marked">That did not go through. Try it again.</Note>
	{/if}

	{#if data.messages.length === 0}
		<Card>
			<Note>Nothing has come in yet.</Note>
			<Note tone="quiet">
				There is nothing to do here until somebody writes. Most collections fill up after the
				link gets posted a second time.
			</Note>
		</Card>
		<Button variant="quiet" href="/o/c/{collection.id}/progress" wide>Ask again</Button>
	{:else}
		{#if data.decidable}
			<Note>{waitingSentence(pending.length)}</Note>
		{/if}

		<div class="queue">
			{#each pending as message (message.id)}
				<MessageCard
					{message}
					recipientName={collection.recipientName}
					recipientTimezone={collection.recipientTimezone}
					decidable={data.decidable}
				/>
			{/each}
		</div>

		{#if decided.length > 0}
			<h2>{data.decidable ? 'Already decided' : 'All of them'}</h2>
			<div class="queue">
				{#each decided as message (message.id)}
					<MessageCard
						{message}
						recipientName={collection.recipientName}
						recipientTimezone={collection.recipientTimezone}
						decidable={data.decidable}
					/>
				{/each}
			</div>
		{/if}
	{/if}

	{#if data.decidable}
		<Note tone="quiet">
			You do not have to finish. If the day comes round with messages still unread, whatever you
			have kept goes through and {collection.recipientName}'s birthday happens anyway.
		</Note>

		{#if collection.state === 'collecting'}
			<form method="POST" action="?/close">
				<Button variant="plain" type="submit">Close it to new messages</Button>
			</form>
		{:else if collection.state === 'moderating'}
			<form method="POST" action="?/reopen">
				<Button variant="plain" type="submit">Let people write again</Button>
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
