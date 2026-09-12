<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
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
	 *
	 * THE TWO SENTENCES THAT USED TO BE FALSE. 'scheduled' said "It will reach
	 * {name} on the day" and 'revealed' said "{name} has these now". Neither is
	 * something this product does: `app.execute_reveal()` unlocks the messages on
	 * the clock, and the recipient hears nothing until the organizer sends them
	 * the link — there is no recipient address anywhere in the schema, and there
	 * is not going to be one. So the sentence now ends with the step that is
	 * actually left, and on the day itself it says that it is the day.
	 */
	function standing(
		collection: { state: string; recipientName: string; isRevealDay: boolean; momentPassed: boolean }
	): string {
		const { state, recipientName, isRevealDay, momentPassed } = collection;
		switch (state) {
			case 'draft':
				return 'Not shared yet.';
			case 'collecting':
				return 'Open for people to write.';
			case 'moderating':
				return 'Closed. Yours to read through.';
			case 'scheduled':
				if (momentPassed) {
					return `Open for ${recipientName} as soon as you send them the link.`;
				}
				if (isRevealDay) {
					return `Today. The messages open on their own; you send ${recipientName} the link.`;
				}
				return `Set for the day. You send ${recipientName} the link when it comes.`;
			case 'revealed':
				return `Ready for ${recipientName}. They see it when you send them the link.`;
			default:
				return '';
		}
	}
</script>

<svelte:head>
	<title>{m.organizer_home_your_collections_appreciation_vault()}</title>
</svelte:head>

<Screen
	eyebrow={m.organizer_home_eyebrow_yours()}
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
				{m.organizer_home_it_is_yours_everything_written()}
			</Note>
			<Note tone="quiet">
				{m.organizer_home_now_is_a_good_moment()}
			</Note>
			<Button variant="quiet" href="/o/account/code">{m.organizer_home_make_a_recovery_code()}</Button>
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
							<span class="standing">{standing(collection)}</span>
						</Card>
					</a>
				</li>
			{/each}
		</ul>
	{/if}

	<Button variant={data.collections.length > 0 ? 'quiet' : 'primary'} href="/o/new" wide>
		{m.organizer_home_start_a_collection()}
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
