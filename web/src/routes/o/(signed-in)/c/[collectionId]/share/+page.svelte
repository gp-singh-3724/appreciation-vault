<script lang="ts">
	import { page } from '$app/state';
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import ShareLink from '$lib/components/organizer/ShareLink.svelte';
	import { formatInstantIn, invitationText, whatsappHref } from '$lib/components/organizer/words';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	const collection = $derived(data.collection);
	const live = $derived(data.links.filter((link) => link.revokedAt === null));

	/**
	 * The link the contributor opens. `/c/[token]` — the token is the opaque
	 * secret itself, in the path, which is why app.html sets
	 * `referrer: no-referrer` and this route sets `cache-control: no-store`.
	 */
	const url = $derived(form?.secret ? `${page.url.origin}/c/${form.secret}` : null);
</script>

<svelte:head>
	<title>The link · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: `Back to ${collection.recipientName}` }}
	eyebrow="Share it"
	title="One link, however you already talk to people"
	lede="Whoever opens it can write something for {collection.recipientName} in about two minutes. They never sign in and they never make an account."
>
	{#if url}
		<Card>
			<!-- The contributors' invitation, written about the recipient to a group
			     of relatives. It is never shown to the recipient: her own link opens
			     WhatsApp with nothing in it (see `whatsappOpenHref`). -->
			<ShareLink
				{url}
				shareHref={whatsappHref(collection.recipientName, url, collection.occasion)}
				shareLabel="Send it on WhatsApp"
				shareText={invitationText(collection.recipientName, collection.occasion, url)}
			/>
		</Card>

		<Note tone="marked">
			Keep this somewhere. It is shown once and cannot be shown again — only a fingerprint of it
			is kept, so nobody, including us, can read it back to you. If it goes missing you can make
			a new one.
		</Note>
	{:else if data.fresh}
		<Card>
			<Note>
				{collection.recipientName}'s collection is ready. It needs a link before anyone can write.
			</Note>
			<form method="POST" action="?/mint">
				<Button variant="primary" type="submit" wide>Make the link</Button>
			</form>
		</Card>
	{:else if live.length > 0}
		<Card>
			<Note>
				There is a link out there already, made on
				{formatInstantIn(live[0].createdAt, collection.recipientTimezone)}. It still works, and it
				cannot be shown again.
			</Note>
			<Note tone="quiet">
				If you have lost it, make another. The old one keeps working until you stop it.
			</Note>
			<form method="POST" action="?/mint">
				<Button variant="quiet" type="submit" wide>Make another link</Button>
			</form>
			<form method="POST" action="?/revoke" class="revoke">
				<input type="hidden" name="linkId" value={live[0].id} />
				<Button variant="plain" type="submit">Stop the old link working</Button>
			</form>
		</Card>
	{:else}
		<Card>
			<Note>Nobody can write anything until there is a link.</Note>
			<form method="POST" action="?/mint">
				<Button variant="primary" type="submit" wide>Make the link</Button>
			</form>
		</Card>
	{/if}

	{#if form?.revoked}
		<Note tone="quiet">
			That link no longer opens. Anything already written stays exactly where it is.
		</Note>
	{/if}

	{#if form?.problem}
		<Note tone="marked">That did not work. Try again in a moment.</Note>
	{/if}

	<Note tone="quiet">
		Nothing anyone writes reaches {collection.recipientName} until you have read it and the day
		arrives.
	</Note>
</Screen>

<style>
	.revoke {
		display: flex;
		justify-content: center;
	}
</style>
