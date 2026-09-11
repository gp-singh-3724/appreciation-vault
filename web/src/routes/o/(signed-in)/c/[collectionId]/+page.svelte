<script lang="ts">
	import { enhance } from '$app/forms';
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import ShareLink from '$lib/components/organizer/ShareLink.svelte';
	import {
		formatInstantIn,
		revealSentence,
		waitingSentence,
		writtenSentence
	} from '$lib/components/organizer/words';

	let { data, form }: { data: PageData; form: ActionData } = $props();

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
	/*
	 * The recipient's own link — how an iPhone recipient gets the reveal at all
	 * (TECH.md §4). Offered once the day is booked, so the organizer can prepare
	 * the message before the birthday; it opens nothing until the clock has
	 * revealed the collection. Minted by an explicit POST, shown on this page,
	 * never fetched on a GET.
	 */
	const linkOfferable = $derived(collection.state === 'scheduled' || revealed);
	const recipientLink = $derived(form && 'recipientLink' in form ? form.recipientLink : null);
	const linkProblem = $derived(form && 'problem' in form ? form.problem : null);
	const linkRevoked = $derived(form && 'recipientLinkRevoked' in form);
	const revokedCount = $derived(form && 'revokedCount' in form ? (form.revokedCount ?? 0) : 0);
	/** Every unrevoked reveal link — each one is claim authority until stopped. */
	const liveLinkCount = $derived(data.liveRecipientLinks.length);
	/*
	 * "Claimed by …" — the one place in the product an email address is shown.
	 * It is shown to the organizer of THIS collection, on a no-store page,
	 * because they are the only person who can tell a right claim from a wrong
	 * one (0010's header: before the first claim, the reveal link is claim
	 * authority; after it, it is not). `null` is "could not tell" and says so.
	 */
	const claim = $derived(data.claim);
	const claimedLine = $derived.by(() => {
		if (!claim?.claimed) return null;
		const who = claim.claimedByEmail ?? 'an account with no email address';
		const when = claim.claimedAt
			? ` on ${formatInstantIn(claim.claimedAt, collection.recipientTimezone)}`
			: '';
		return `${collection.recipientName}'s vault is on an account now — claimed by ${who}${when}.`;
	});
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

	{#if claim?.claimed}
		<Card>
			<span class="label">In the app</span>
			<Note>{claimedLine}</Note>
			{#if claim.claimedVia === 'recovery_code'}
				<Note tone="quiet">It moved there with a recovery code.</Note>
			{:else if claim.claimedVia === 'handover'}
				<Note tone="quiet">It moved there with the handover code you gave them.</Note>
			{/if}
			<Note tone="quiet">
				If that is not {collection.recipientName}'s address, tell us. The link can no longer
				move the vault to anyone else, and nothing here can move it back — that is a
				conversation, not a button.
			</Note>
		</Card>
	{/if}

	{#if linkOfferable}
		<Card>
			<span class="label">The link for {collection.recipientName}</span>
			{#if recipientLink}
				<ShareLink
					url={recipientLink}
					recipientName={collection.recipientName}
					shareLabel="Send it to {collection.recipientName} on WhatsApp"
				/>
				<Note tone="quiet">
					{#if revealed}
						It opens now. Only {collection.recipientName} should have it.
					{:else}
						It opens on the day, not before — sending it early shows nothing. Only
						{collection.recipientName} should have it.
					{/if}
				</Note>
				<Note tone="marked">
					Shown once. It is also how {collection.recipientName} brings these into the app —
					whoever opens it first and signs in gets the vault. If it goes to the wrong
					person, stop it here and make another.
				</Note>
			{:else}
				<Note tone="quiet">
					{#if revealed}
						What {collection.recipientName} opens to read the messages — on any phone,
						with no app — and then keeps, in the app, on an account of their own.
					{:else}
						What {collection.recipientName} will open on the day — on any phone, with no
						app. You can get it now and send it when the time comes.
					{/if}
				</Note>
				{#if liveLinkCount > 0 && !claim?.claimed}
					<Note tone="quiet">
						{#if liveLinkCount === 1}
							There is a link out there already, made on
							{formatInstantIn(data.liveRecipientLinks[0].createdAt, collection.recipientTimezone)}.
							It still works, and it cannot be shown again. If it went to the wrong
							person, stop it before they sign in with it.
						{:else}
							There are {liveLinkCount} links out there already, the newest made on
							{formatInstantIn(data.liveRecipientLinks[0].createdAt, collection.recipientTimezone)}.
							Every one of them still works, and none can be shown again. If any went
							to the wrong person, stop them all before someone signs in with one.
						{/if}
					</Note>
				{/if}
				{#if linkProblem === 'refused'}
					<Note tone="marked">The link could not be made. Try again in a moment.</Note>
				{:else if linkProblem === 'not_scheduled'}
					<Note tone="marked">Set the day first.</Note>
				{/if}
				{#if linkRevoked}
					<Note tone="quiet">
						{revokedCount > 1 ? `Those ${revokedCount} links` : 'That link'} no longer
						{revokedCount > 1 ? 'open' : 'opens'}, and can no longer claim anything.
					</Note>
				{/if}
				<form method="POST" action="?/recipientLink" use:enhance>
					<Button type="submit" variant="quiet" wide>
						{liveLinkCount > 0 ? 'Make another link' : 'Get the link'} for {collection.recipientName}
					</Button>
				</form>
				{#if liveLinkCount > 0 && !claim?.claimed}
					<!-- Revokes every live reveal link, not only the newest: an older one is
					     still claim authority until it is stopped. -->
					<form method="POST" action="?/revokeRecipientLink" use:enhance>
						<Button type="submit" variant="plain">
							{liveLinkCount === 1 ? 'Stop the old link working' : `Stop all ${liveLinkCount} old links working`}
						</Button>
					</form>
				{/if}
			{/if}
		</Card>
	{/if}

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
