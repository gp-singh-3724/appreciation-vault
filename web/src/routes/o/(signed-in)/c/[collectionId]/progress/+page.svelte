<script lang="ts">
	import { page } from '$app/state';
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import Roster from '$lib/components/organizer/Roster.svelte';
	import ShareLink from '$lib/components/organizer/ShareLink.svelte';
	import { nudgeHref, nudgeText, writtenSentence } from '$lib/components/organizer/words';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	const collection = $derived(data.collection);
	const nudgeUrl = $derived(form?.secret ? `${page.url.origin}/c/${form.secret}` : null);
</script>

<svelte:head>
	<title>Who has written · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: `Back to ${collection.recipientName}` }}
	eyebrow="How it is going"
	title="Who has written"
	lede="Nothing here is a target. People write when something comes back to them, which is usually not the day you asked."
>
	<Card>
		<Note>{writtenSentence(collection.recipientName, data.authorNames, data.anonymousCount)}</Note>
		{#if data.anonymousCount > 0 && data.authorNames.length === 0}
			<!--
				0011 §1 gave the organizer the contributor's name, so this is now the
				fallback rather than the normal case: a deployment without that
				migration, or an author row that has gone. It still says so plainly
				instead of inventing "Anonymous".
			-->
			<Note tone="quiet">
				Their names are not being shown to you here. What they wrote is, on the reading screen.
			</Note>
		{/if}
	</Card>

	<Card>
		<h2>The people you asked</h2>
		<Roster collectionId={collection.id} writtenNames={data.authorNames} />
	</Card>

	<Card>
		<h2>Ask again</h2>
		{#if nudgeUrl}
			<Note tone="quiet">
				A fresh link, and a short message you can send. The old link still works.
			</Note>
			<ShareLink
				url={nudgeUrl}
				shareHref={nudgeHref(collection.recipientName, nudgeUrl)}
				shareLabel="Send the reminder on WhatsApp"
				shareText={nudgeText(collection.recipientName, nudgeUrl)}
			/>
		{:else}
			<Note>
				Most collections fill up on the second ask rather than the first. A reminder makes a new
				link you can paste wherever the first one went.
			</Note>
			<form method="POST" action="?/nudge">
				<Button variant="quiet" type="submit" wide>Make a reminder to send</Button>
			</form>
		{/if}
		{#if form?.problem}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}
	</Card>

	<Note tone="quiet">
		Nobody is chased by this product. No reminder emails, no countdowns, nothing that arrives
		unasked — anything that goes out, you send.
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
</style>
