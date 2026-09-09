<script lang="ts">
	import type { PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import {
		formatInstantIn,
		revealSentence,
		waitingSentence,
		writtenSentence
	} from '$lib/components/organizer/words';

	let { data }: { data: PageData } = $props();

	const collection = $derived(data.collection);

	/*
	 * The counts arriving from the load are integers, and they stop being
	 * integers here. Every one of them goes through the word helpers before it
	 * reaches the DOM — DESIGN.md §13: "A number turns love into a score."
	 * There is no chip, no badge and no ratio on this screen, and there is not
	 * going to be one.
	 */
	const written = $derived(
		writtenSentence(collection.recipientName, data.authorNames, data.anonymousCount)
	);
	const waiting = $derived(waitingSentence(data.pendingCount));
	const anythingArrived = $derived(data.authorNames.length + data.anonymousCount > 0);
	const revealed = $derived(collection.state === 'revealed');
</script>

<svelte:head>
	<title>For {collection.recipientName} · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o', label: 'All your collections' }}
	eyebrow="Collecting for"
	title={collection.recipientName}
	lede={revealSentence(
		collection.revealLocalDate,
		collection.revealLocalTime,
		collection.revealTimezone,
		collection.recipientName
	)}
>
	<Card>
		<Note>{written}</Note>
		{#if collection.deadlineAt && !revealed}
			<Note tone="quiet">
				You told people the last day to write is
				{formatInstantIn(collection.deadlineAt, collection.recipientTimezone)}.
			</Note>
		{/if}
	</Card>

	<div class="paths">
		{#if !revealed}
			<a href="/o/c/{collection.id}/share">
				<Card sunken>
					<span class="label">The link</span>
					<span class="sub">Copy it, or send it straight to a WhatsApp group.</span>
				</Card>
			</a>

			<a href="/o/c/{collection.id}/progress">
				<Card sunken>
					<span class="label">Who has written</span>
					<span class="sub">And a way to ask the ones who have not.</span>
				</Card>
			</a>
		{/if}

		<a href="/o/c/{collection.id}/review">
			<Card sunken>
				<span class="label">{revealed ? 'What you sent' : 'Read what has come in'}</span>
				<span class="sub">
					{#if revealed}
						{collection.recipientName} has these now, so they are no longer yours to change.
					{:else}
						{waiting}
					{/if}
				</span>
			</Card>
		</a>

		{#if !revealed}
			<a href="/o/c/{collection.id}/schedule">
				<Card sunken>
					<span class="label">Set the day</span>
					<span class="sub">
						{#if collection.state === 'scheduled'}
							Set. It happens whatever else does.
						{:else if data.approvedCount === 0}
							Once something has come in and you have read it.
						{:else}
							Book the reveal so it happens without you.
						{/if}
					</span>
				</Card>
			</a>
		{/if}
	</div>

	{#if !anythingArrived && !revealed}
		<Note tone="quiet">
			Nothing yet is normal. Most collections sit still for a few days and then arrive all at
			once, usually after someone posts the link a second time.
		</Note>
	{/if}

	{#if !revealed}
		<Button variant="quiet" href="/o/c/{collection.id}/share" wide>Share the link</Button>
	{/if}
</Screen>

<style>
	.paths {
		display: flex;
		flex-direction: column;
		gap: var(--av-layout-row-gap);
	}

	.paths a {
		text-decoration: none;
		display: block;
	}

	.label {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		color: var(--av-colour-ink);
	}

	.sub {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
