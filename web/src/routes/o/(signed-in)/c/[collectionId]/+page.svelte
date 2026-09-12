<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import { enhance } from '$app/forms';
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import ShareLink from '$lib/components/organizer/ShareLink.svelte';
	import {
		formatInstantIn,
		formatLocalTime,
		revealSentence,
		waitingSentence,
		whatsappOpenHref,
		writtenSentence
	} from '$lib/components/organizer/words';
	import { REVOKE_CONFIRM_FIELD, REVOKE_CONFIRM_VALUE } from '$lib/recipient';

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
	 * THE DAY ITSELF, AND THE ONE STEP THAT IS NOT AUTOMATIC.
	 *
	 * `app.execute_reveal()` unlocks the messages on the clock and NOTHING
	 * reaches the recipient: the product holds no recipient address by design and
	 * the reveal link is pasted into WhatsApp by a human. So on the day — decided
	 * in the RECIPIENT's zone, because 09:00 in Chennai is 03:30 in London — this
	 * screen says so without being asked, with the link right there to mint.
	 * This is the reminder that needs no memory; the .ics offered at booking is
	 * the one that reaches the organizer when this page is closed.
	 */
	const sendingDay = $derived(
		(collection.state === 'scheduled' || revealed) &&
			(data.revealDay.today || data.revealDay.momentPassed)
	);
	const unlocked = $derived(revealed || data.revealDay.momentPassed);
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
	/*
	 * THE CLAIM AS THE ACTION JUST SAW IT, WHICH THE LOAD HAS NOT.
	 *
	 * `use:enhance` re-runs the load only on success, so a `fail(409)` leaves
	 * `data.claim` exactly as this page was rendered — and the stale page is the
	 * whole reason the refusal exists: drawn while nobody had claimed, tapped
	 * after somebody did. Driving the confirm branch off the refusal's own
	 * answer means the organizer is told what happened and can confirm, instead
	 * of a screen that says nothing and a button that can only refuse again.
	 *
	 * `null` is still "could not tell", and it still counts as claimed — the
	 * same rule `decideRevoke` applies server-side.
	 */
	const claimedNow = $derived(form && 'claimedNow' in form ? (form.claimedNow ?? null) : null);
	const revokeNeedsConfirm = $derived(
		linkProblem === 'claimed_confirm' || claim?.claimed !== false
	);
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
	eyebrow={m.organizer_collection_eyebrow_collecting_for()}
	title={collection.recipientName}
	lede={revealSentence(
		collection.revealLocalDate,
		collection.revealLocalTime,
		collection.revealTimezone,
		collection.recipientName
	)}
>
	{#if sendingDay}
		<!--
			Not a badge and not a counter (DESIGN.md §13) — a sentence about the one
			thing only this person can do, on the one day it has to be done.
		-->
		<Card>
			<span class="label">Today</span>
			{#if unlocked}
				<Note>
					The messages are open. {collection.recipientName} has not been told anything — nobody
					is told anything by us — so nothing reaches them until you send the link below.
				</Note>
			{:else}
				<Note>
					It is the day, where {collection.recipientName} is. The messages unlock on their own
					at {formatLocalTime(collection.revealLocalTime)}, their time; what does not happen on its own is the
					link. Make it here and send it whenever suits them.
				</Note>
			{/if}
		</Card>
	{/if}

	<Card>
		{#if revealed}
			<Note>{collection.recipientName} has what you kept.</Note>
			{#if data.pendingCount > 0}
				<Note tone="quiet">
					{waiting} Those missed the first moment and are not lost — read one now and it goes to
					{collection.recipientName} then.
				</Note>
			{/if}
		{:else}
			<Note>{written}</Note>
		{/if}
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
					<span class="sub">{m.organizer_collection_copy_it_or_send_it()}</span>
				</Card>
			</a>

			<a href="/o/c/{collection.id}/progress">
				<Card sunken>
					<span class="label">{m.organizer_collection_who_has_written()}</span>
					<span class="sub">{m.organizer_collection_and_a_way_to_ask()}</span>
				</Card>
			</a>
		{/if}

		<a href="/o/c/{collection.id}/review">
			<Card sunken>
				<span class="label">
					{revealed ? (data.pendingCount > 0 ? 'Still to read' : 'What you sent') : 'Read what has come in'}
				</span>
				<span class="sub">
					{#if revealed && data.pendingCount > 0}
						<!--
							0008 §3 gates the organizer on the ITEM's reveal, not the
							collection's, and a late approval is delivered the moment it is
							made. So this is still work, and it still sends.
						-->
						{waiting} Reading one now still sends it to {collection.recipientName}.
					{:else if revealed}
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
					<span class="label">{m.organizer_collection_set_the_day()}</span>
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
			<span class="label">{m.organizer_collection_in_the_app()}</span>
			<Note>{claimedLine}</Note>
			{#if claim.claimedVia === 'recovery_code'}
				<Note tone="quiet">{m.organizer_collection_it_moved_there_with_a()}</Note>
			{:else if claim.claimedVia === 'handover'}
				<Note tone="quiet">{m.organizer_collection_it_moved_there_with_the()}</Note>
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
				<!--
					WhatsApp opens empty, on purpose (`whatsappOpenHref`). This is the
					one message in the product that goes to the recipient herself, and
					the sentence in it should be the organizer's own — not a canned
					invitation written about her in the third person, which is what a
					defaulted `shareHref` used to put there.
				-->
				<ShareLink url={recipientLink} shareHref={whatsappOpenHref()} shareLabel={m.organizer_collection_shareLabel_open_whatsapp()} />
				<Note tone="quiet">
					Copy it, open your chat with {collection.recipientName}, and say it in your own
					words — the button opens WhatsApp with nothing written in it.
				</Note>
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
					<Note tone="marked">{m.organizer_collection_the_link_could_not_be()}</Note>
				{:else if linkProblem === 'not_scheduled'}
					<Note tone="marked">{m.organizer_collection_set_the_day_first()}</Note>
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
				{#if liveLinkCount > 0 && !revokeNeedsConfirm}
					<!-- Revokes every live reveal link, not only the newest: an older one is
					     still claim authority until it is stopped. -->
					<form method="POST" action="?/revokeRecipientLink" use:enhance>
						<Button type="submit" variant="plain">
							{liveLinkCount === 1 ? 'Stop the old link working' : `Stop all ${liveLinkCount} old links working`}
						</Button>
					</form>
				{:else if liveLinkCount > 0}
					<!--
						Claimed, or we could not tell — and `decideRevoke` treats those the
						same way, because failing closed here costs one extra tap and
						failing open costs a recipient her messages.

						The link is no longer claim authority once somebody has signed in
						with it, but it is still a READER: `/v/<vaultToken>` is minted from
						it, so on an iPhone it is how the recipient reads these at all. The
						action refuses an unconfirmed POST; this is the confirmation, and it
						exists because the wrong-claim case is the only case the copy above
						is written for.

						`claim?.claimed === false` rather than `!claim?.claimed`: `null` is
						"could not tell", and the old test read it as "not claimed".

						`revokeNeedsConfirm` also brings this branch out when the ACTION
						refused — a page drawn before the claim would otherwise keep drawing
						the unconfirmed button above and say nothing at all about the 409.
					-->
					<Note tone="quiet">
						{#if (claimedNow ?? claim?.claimed)}
							{liveLinkCount === 1 ? 'That link' : 'Those links'} can no longer move the
							vault to anyone. What {liveLinkCount === 1 ? 'it' : 'they'} can still do is
							open the messages to read, on the web, with no account — which on an iPhone
							is how {collection.recipientName} reads them at all. Stopping
							{liveLinkCount === 1 ? 'it' : 'them'} now takes that away, and it does not
							undo the claim.
						{:else}
							We could not check just now whether anyone has signed in with
							{liveLinkCount === 1 ? 'it' : 'them'}. If somebody has, the same link is
							also how {collection.recipientName} reads these on a phone with no app, and
							stopping it takes that away.
						{/if}
					</Note>
					{#if linkProblem === 'claimed_confirm'}
						<Note tone="marked">
							{#if claimedNow === true && claim?.claimed === false}
								Somebody signed in with {liveLinkCount === 1 ? 'that link' : 'one of those links'}
								while this page was open, so nothing has been stopped.
							{:else}
								Nothing has been stopped yet.
							{/if}
							Do it only if the link went to the wrong person — and then tell us, because
							moving the vault back is a conversation rather than a button.
						</Note>
					{/if}
					<form method="POST" action="?/revokeRecipientLink" use:enhance>
						<input type="hidden" name={REVOKE_CONFIRM_FIELD} value={REVOKE_CONFIRM_VALUE} />
						<Button type="submit" variant="plain">
							{liveLinkCount === 1
								? 'Stop that link anyway'
								: `Stop all ${liveLinkCount} links anyway`}
						</Button>
					</form>
				{/if}
			{/if}
		</Card>
	{/if}

	{#if !anythingArrived && !revealed}
		<Note tone="quiet">
			{m.organizer_collection_nothing_yet_is_normal_most()}
		</Note>
	{/if}

	{#if !revealed}
		<Button variant="quiet" href="/o/c/{collection.id}/share" wide>{m.organizer_collection_share_the_link()}</Button>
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
