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
			<!--
				WHAT THIS USED TO SAY: "It happens on its own now — you do not need to
				be awake, online, or anywhere near this page." The first half is true
				and the second is not. `app.execute_reveal()` unlocks the messages on
				the clock with nobody watching; what it cannot do is tell the
				recipient, because this product holds no address for them and will not
				(surprise is the default, and no outbound message may name them). The
				reveal link is minted by the organizer and sent by the organizer. At
				09:00 Asia/Kolkata for a grandmother in Chennai that is 03:30 in
				London — which is why the truthful sentence comes with a calendar
				entry rather than a reminder to remember.
			-->
			<Note>
				This is booked. The messages unlock on their own at that moment, whether or not anyone
				is awake or online.
			</Note>
			<Note>
				One thing is still yours: {collection.recipientName} is told nothing by us. You send them
				the link, and nothing reaches them until you do.
			</Note>
			<Note tone="quiet">
				Put it in your own calendar and it will find you — it reminds you the day before and
				again at the moment, and it names nobody, in case they see your screen.
			</Note>
			<!--
				An endpoint, not a page: the response carries
				`content-disposition: attachment`, so the browser saves it rather than
				navigating anywhere. Nothing is minted by this GET — the event points at
				the collection page, where the link is minted by an explicit POST and
				shown once. A bearer secret in a file that syncs to somebody's calendar
				cloud would be a different thing entirely.
			-->
			<Button variant="quiet" href="/o/c/{collection.id}/reveal.ics">
				Add it to your calendar
			</Button>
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
		Booking. The product is free: once something is approved, the organizer
		books the day, and from then on the reveal is the clock's (TECH.md §7.1).
	-->
	<Card>
		<h2>Booking it</h2>

		{#if stage === 'revealed'}
			<Note>
				The moment has come and gone. What you had kept is open for {collection.recipientName} —
				send them the link from their collection page if you have not already.
			</Note>
			{#if data.pendingCount > 0}
				<Note tone="quiet">
					{waitingSentence(data.pendingCount)} Those missed the first moment, and they are not
					lost: read one now and it goes to {collection.recipientName} then.
				</Note>
			{/if}
		{:else if stage === 'scheduled'}
			<Note>
				Booked. The unlocking is out of everyone's hands now, including yours — it happens on the
				day even if you never open this again.
			</Note>
			{#if data.pendingCount > 0}
				<!--
					0008 §3 gates the organizer on the ITEM's revealed_at, and
					t_item_reveal_late_approval (0004) delivers a late approval the moment
					it is made. "Will not be included" was therefore not "not in the first
					moment" but "never", and the UI was the only thing making it true —
					see the header of review/+page.server.ts.
				-->
				<Note tone="quiet">
					{waitingSentence(data.pendingCount)} Anything you have not read by then is not in the
					first moment — and not lost either. Read it afterwards and it goes to
					{collection.recipientName} then.
				</Note>
			{/if}
		{:else if stage === 'not_yet'}
			<Note>Nothing has been kept yet, so there is nothing to send.</Note>
			<Note tone="quiet">
				Read what has come in first — you book the day once you know there is something worth
				booking it for.
			</Note>
			<Button variant="quiet" href="/o/c/{collection.id}/review" wide>Read what came in</Button>
		{:else if stage === 'ready'}
			<Note>
				Booking puts the unlocking on a clock rather than on you. Sending {collection.recipientName}
				the link stays with you, and you can take a calendar reminder for it when you book.
			</Note>
			<form method="POST" action="?/schedule">
				<Button variant="primary" type="submit" wide>Book the reveal</Button>
			</form>
		{/if}

		{#if form?.problem === 'moment_passed'}
			<Note tone="marked">
				That day and time have already gone by. Choose a later one above and try again.
			</Note>
		{:else if form?.problem === 'gone' || form?.problem === 'refused'}
			<Note tone="marked">That did not go through. Try it again.</Note>
		{/if}
	</Card>

	<!--
		WHAT THIS USED TO SAY: "…whether or not anyone ever collects for them
		again." It was written when a person could only ever receive one
		collection — `create_collection` minted a fresh person and a fresh vault
		every time, so a second collection for the same person made a second
		vault and the first one was orphaned. That is the thing the two doors
		fixed (docs/review/DECISIONS-2026-09-11.md §1), so the sentence is now
		false in the one direction that matters: next year's birthday fills the
		SAME vault, and STRATEGY.md §3 calls that the whole point of the product.
		The reassurance it was carrying — this is theirs and it is free — is true
		and is kept.
	-->
	<Note tone="quiet">
		This costs nothing, now or later. {collection.recipientName}'s vault stays theirs for as long
		as they want it, and anything anyone collects for them after this lands in the same one,
		alongside these.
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
