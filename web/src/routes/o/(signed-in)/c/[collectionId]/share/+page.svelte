<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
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
	<title>{m.organizer_share_page_title()}</title>
</svelte:head>

<Screen
	back={{ href: `/o/c/${collection.id}`, label: m.organizer_share_back({ name: collection.recipientName }) }}
	eyebrow={m.organizer_share_eyebrow()}
	title={m.organizer_share_title()}
	lede={m.organizer_share_lede({ name: collection.recipientName })}
>
	{#if url}
		<Card>
			<!-- The contributors' invitation, written about the recipient to a group
			     of relatives. It is never shown to the recipient: her own link opens
			     WhatsApp with nothing in it (see `whatsappOpenHref`). -->
			<ShareLink
				{url}
				shareHref={whatsappHref(collection.recipientName, url, collection.occasion)}
				shareLabel={m.organizer_share_whatsapp()}
				shareText={invitationText(collection.recipientName, collection.occasion, url)}
			/>
		</Card>

		<Note tone="marked">
			{m.organizer_share_keep_note()}
		</Note>
	{:else if data.fresh}
		<Card>
			<Note>
				{m.organizer_share_ready({ name: collection.recipientName })}
			</Note>
			<form method="POST" action="?/mint">
				<Button variant="primary" type="submit" wide>{m.organizer_share_make()}</Button>
			</form>
		</Card>
	{:else if live.length > 0}
		<Card>
			<Note>
				{m.organizer_share_exists({
					date: formatInstantIn(live[0].createdAt, collection.recipientTimezone)
				})}
			</Note>
			<Note tone="quiet">
				{m.organizer_share_lost()}
			</Note>
			<form method="POST" action="?/mint">
				<Button variant="quiet" type="submit" wide>{m.organizer_share_make_another()}</Button>
			</form>
			<form method="POST" action="?/revoke" class="revoke">
				<input type="hidden" name="linkId" value={live[0].id} />
				<Button variant="plain" type="submit">{m.organizer_share_stop_old()}</Button>
			</form>
		</Card>
	{:else}
		<Card>
			<Note>{m.organizer_share_none_yet()}</Note>
			<form method="POST" action="?/mint">
				<Button variant="primary" type="submit" wide>{m.organizer_share_make()}</Button>
			</form>
		</Card>
	{/if}

	{#if form?.revoked}
		<Note tone="quiet">
			{m.organizer_share_revoked()}
		</Note>
	{/if}

	{#if form?.problem}
		<Note tone="marked">{m.organizer_share_problem()}</Note>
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
