<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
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
	<title>{m.organizer_progress_who_has_written_appreciation_vault()}</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: `Back to ${collection.recipientName}` }}
	eyebrow={m.organizer_progress_eyebrow_how_it_is_going()}
	title={m.organizer_progress_title_who_has_written()}
	lede={m.organizer_progress_lede_nothing_here_is_a_target()}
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
				{m.organizer_progress_their_names_are_not_being()}
			</Note>
		{/if}
	</Card>

	<Card>
		<h2>{m.organizer_progress_the_people_you_asked()}</h2>
		<Roster collectionId={collection.id} writtenNames={data.authorNames} />
	</Card>

	<Card>
		<h2>{m.organizer_progress_ask_again()}</h2>
		{#if nudgeUrl}
			<Note tone="quiet">
				{m.organizer_progress_a_fresh_link_and_a()}
			</Note>
			<ShareLink
				url={nudgeUrl}
				shareHref={nudgeHref(collection.recipientName, nudgeUrl)}
				shareLabel={m.organizer_progress_shareLabel_send_the_reminder_on_whatsapp()}
				shareText={nudgeText(collection.recipientName, nudgeUrl)}
			/>
		{:else}
			<Note>
				{m.organizer_progress_most_collections_fill_up_on()}
			</Note>
			<form method="POST" action="?/nudge">
				<Button variant="quiet" type="submit" wide>{m.organizer_progress_make_a_reminder_to_send()}</Button>
			</form>
		{/if}
		{#if form?.problem}
			<Note tone="marked">{m.organizer_progress_that_did_not_work_try()}</Note>
		{/if}
	</Card>

	<Note tone="quiet">
		{m.organizer_progress_nobody_is_chased_by_this()}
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
