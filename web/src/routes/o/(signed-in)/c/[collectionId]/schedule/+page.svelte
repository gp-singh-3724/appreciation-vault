<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import { revealSentence, waitingSentence } from '$lib/components/organizer/words';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	const collection = $derived(data.collection);
	const stage = $derived(form?.scheduled ? 'scheduled' : data.stage);
	const locked = $derived(stage === 'scheduled' || stage === 'revealed');
</script>

<svelte:head>
	<title>Set the day · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: `Back to ${collection.recipientName}` }}
	eyebrow="The day itself"
	title={locked ? 'It is set' : 'Set the day'}
	lede={revealSentence(
		collection.revealLocalDate,
		collection.revealLocalTime,
		collection.revealTimezone,
		collection.recipientName
	)}
>
	<!--
		The reveal intent — a local date, a local time and a place. Never an
		instant. The three fields stay together because they only mean anything
		together (FEATURES.md §3.1).
	-->
	<Card>
		<h2>When {collection.recipientName} sees them</h2>

		{#if locked}
			<Note>
				This is booked. It happens on its own now — you do not need to be awake, online, or
				anywhere near this page.
			</Note>
			{#if form?.problem === 'already_booked'}
				<!--
					A tab opened before booking, submitted after. Nothing changed, and
					saying so is kinder than a silent no-op: the day above is the day.
				-->
				<Note tone="marked">
					The day was already booked, so nothing was changed. What is written above is what
					happens.
				</Note>
			{/if}
		{:else}
			<form method="POST" action="?/intent" class="intent">
				<Field id="revealLocalDate" label="The day">
					<input
						id="revealLocalDate"
						name="revealLocalDate"
						type="date"
						required
						value={collection.revealLocalDate}
					/>
				</Field>
				<Field id="revealLocalTime" label="The time, where they are">
					<input
						id="revealLocalTime"
						name="revealLocalTime"
						type="time"
						required
						value={collection.revealLocalTime}
					/>
				</Field>
				<Field
					id="revealTimezone"
					label="Where they are"
					hint="Their clock decides, not yours. This is what makes the day right when either of you travels."
				>
					<select id="revealTimezone" name="revealTimezone" required value={collection.revealTimezone}>
						{#each data.timezones as zone (zone)}
							<option value={zone}>{zone.replace(/_/g, ' ')}</option>
						{/each}
					</select>
				</Field>
				<Button variant="quiet" type="submit">Save the day and time</Button>
			</form>

			{#if form?.intentSaved}
				<Note tone="quiet">Saved.</Note>
			{:else if form?.problem === 'intent'}
				<Note tone="marked">A day, a time and a place are all needed.</Note>
			{/if}
		{/if}
	</Card>

	<!--
		The payment state machine. STRATEGY.md §3 as corrected: paying is a
		precondition of BOOKING, and once booked the reveal fires whatever
		happens to the card afterwards.
	-->
	<Card>
		<h2>Booking it</h2>

		{#if stage === 'revealed'}
			<Note>{collection.recipientName} has them. This is done.</Note>
		{:else if stage === 'scheduled'}
			<Note>
				Booked. From here it is out of everyone's hands, including yours — it fires on the day
				even if your card expires, even if you never open this again.
			</Note>
			{#if data.pendingCount > 0}
				<Note tone="quiet">
					{waitingSentence(data.pendingCount)} Whatever you have not read by then simply will not
					be included. The birthday still happens.
				</Note>
			{/if}
		{:else if stage === 'not_yet'}
			<Note>Nothing has been kept yet, so there is nothing to send.</Note>
			<Note tone="quiet">
				Read what has come in first — you book the day once you know there is something worth
				booking it for.
			</Note>
			<Button variant="quiet" href="/o/c/{collection.id}/review" wide>Read what came in</Button>
		{:else if stage === 'due'}
			<Note>
				Paying is what books the day. After that the reveal is on a clock rather than on you.
			</Note>
			<form method="POST" action="?/pay">
				<Button variant="primary" type="submit" wide>Pay and book the day</Button>
			</form>
			{#if form?.paymentNotWired}
				<Note tone="marked">
					Payment is not connected in this build, so nothing was charged and nothing was booked.
					Everything else here works — the messages are safe and the day is saved.
				</Note>
			{/if}
		{:else if stage === 'settled'}
			<Note>Paid. One more step and the day is booked.</Note>
			<form method="POST" action="?/schedule">
				<Button variant="primary" type="submit" wide>Book the reveal</Button>
			</form>
		{/if}

		{#if form?.problem === 'unpaid'}
			<Note tone="marked">The day cannot be booked until it is paid for.</Note>
		{:else if form?.problem === 'moment_passed'}
			<Note tone="marked">
				That day and time have already gone by. Choose a later one above and try again.
			</Note>
		{:else if form?.problem === 'gone' || form?.problem === 'refused'}
			<Note tone="marked">That did not go through. Try it again.</Note>
		{/if}
	</Card>

	<Note tone="quiet">
		You pay once, for this collection.
		{collection.recipientName}'s vault stays free for as long as they want it, whether or not
		anyone ever collects for them again.
	</Note>
</Screen>

<style>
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

	.intent {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-lg);
		align-items: flex-start;
	}

	.intent :global(> div) {
		width: 100%;
	}
</style>
