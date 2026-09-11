<script lang="ts">
	import type { PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import { formatLocalDate, revealSentence } from '$lib/components/organizer/words';

	let { data }: { data: PageData } = $props();

	/**
	 * State said as a sentence about people, never as a status chip. DESIGN.md
	 * §13 — the moment this reads as a dashboard the product has lost.
	 */
	function standing(state: string, recipientName: string): string {
		switch (state) {
			case 'draft':
				return 'Not shared yet.';
			case 'collecting':
				return 'Open for people to write.';
			case 'moderating':
				return 'Closed. Yours to read through.';
			case 'scheduled':
				return `Set. It will reach ${recipientName} on the day.`;
			case 'revealed':
				return `${recipientName} has these now.`;
			default:
				return '';
		}
	}
</script>

<svelte:head>
	<title>Your collections · Appreciation Vault</title>
</svelte:head>

<Screen
	eyebrow="Yours"
	title={data.collections.length > 0 ? 'What you are collecting' : 'Collect something for someone'}
	lede={data.collections.length > 0
		? undefined
		: 'You pick the person and the day. A handful of people each write down one thing they remember, and it all arrives at once.'}
>
	{#if data.justClaimed}
		<!--
			Arrived from /o/account/claim. The vault is bound to this account now;
			what it holds is read in the app, not here — this surface is the
			organizer's. Say so, and point at the one thing worth doing next.
		-->
		<Card>
			<Note>
				It is yours. Everything written for you is on this account now — sign in to the app with
				the same address and it will be there.
			</Note>
			<Note tone="quiet">
				Now is a good moment to make a recovery code, so that losing this mailbox one day is not
				the end of it.
			</Note>
			<Button variant="quiet" href="/o/account/code">Make a recovery code</Button>
		</Card>
	{/if}

	{#if data.collections.length > 0}
		<ul class="list">
			{#each data.collections as collection (collection.id)}
				<li>
					<a href="/o/c/{collection.id}">
						<Card sunken>
							<span class="name">For {collection.recipientName}</span>
							<span class="when">{formatLocalDate(collection.revealLocalDate)}</span>
							<span class="standing">{standing(collection.state, collection.recipientName)}</span>
						</Card>
					</a>
				</li>
			{/each}
		</ul>
	{/if}

	<Button variant={data.collections.length > 0 ? 'quiet' : 'primary'} href="/o/new" wide>
		Start a collection
	</Button>

	{#if data.collections.length > 0}
		{@const next = data.collections[0]}
		<Note tone="quiet">
			{revealSentence(
				next.revealLocalDate,
				next.revealLocalTime,
				next.revealTimezone,
				next.recipientName
			)}
		</Note>
	{/if}
</Screen>

<style>
	.list {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: var(--av-layout-row-gap);
	}

	.list a {
		text-decoration: none;
		display: block;
	}

	.name {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		color: var(--av-colour-ink);
	}

	.when {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-muted);
	}

	.standing {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
