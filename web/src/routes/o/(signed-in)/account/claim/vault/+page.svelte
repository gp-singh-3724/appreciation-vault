<script lang="ts">
	/**
	 * "These are yours now", said somewhere that is true when the reader is on an
	 * iPhone — which, for the people this page is for, is most of them.
	 *
	 * THE REGISTER IS THE RECIPIENT'S, NOT THE ORGANIZER'S. Nothing here says
	 * collection, contributor, moderation or reveal. `AuthCopy.kt`'s first rule
	 * applies word for word: never imply the vault is behind the account. The
	 * account is a SECOND way in — the link they were sent still opens the same
	 * messages, and nothing on this page suggests otherwise.
	 *
	 * No count, anywhere (DESIGN.md §13). The page never says how many messages
	 * are in there, and it does not name anyone who wrote.
	 */
	import type { PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data }: { data: PageData } = $props();

	/**
	 * NO VAULT IS NOT A FAULT. A vault belongs to the recipient person a
	 * collection was made for (0005), so an organizer who has only ever
	 * collected for other people has none — and /o/account offers this page to
	 * everyone. Saying "we cannot make that link on this deployment" to them
	 * would invent a breakage and then reassure them about a link they were
	 * never sent. The deployment sentence is kept for the one state that is
	 * actually a deployment problem.
	 */
	const noVault = $derived(data.vaultPath === null && data.reason === 'none');
</script>

<svelte:head>
	<!-- No name, no occasion: a tab title is read over a shoulder. -->
	<title>Your messages · Appreciation Vault</title>
</svelte:head>

<Screen
	title={data.justKept ? 'These are yours now' : 'Your messages'}
	lede={data.justKept
		? 'They are on this account. You can open them from here whenever you like, on this phone or any other, by signing in with the same address.'
		: noVault
			? 'This is where messages written for you appear, once they are on this account.'
			: 'Signed in, on any device, whenever you want them. Nothing here expires and nothing needs an app.'}
>
	{#if data.vaultPath}
		<Card>
			<Note>
				Read them here, in the browser — one at a time, the way they arrived. There is nothing
				to install.
			</Note>
			<!--
				A signed capability minted from this session, not a bearer link out of
				a chat thread. `rel="noreferrer"` belongs to /o's no-referrer header
				already; this is an ordinary same-site link.
			-->
			<Button variant="primary" href={data.vaultPath} wide>Open your messages</Button>
			{#if data.anythingRevealed === false}
				<Note tone="quiet">
					There is nothing in there to read yet. If somebody is collecting these for a day
					that has not arrived, they appear on the day and not before — you do not have to
					come back and check.
				</Note>
			{/if}
		</Card>
	{:else if noVault}
		<Card>
			<Note>
				There is nothing here to open yet. Messages appear on this page once a collection
				somebody made for you has been kept on this account — with the link they send you on
				the day.
			</Note>
			<Note tone="quiet">
				Collections you are putting together for other people are not here. Those belong to the
				person they are for, and they land in that person's vault, not in yours.
			</Note>
			<Button variant="quiet" href="/o/account/claim" wide>Keep messages you were sent</Button>
		</Card>
	{:else}
		<Card>
			<Note tone="marked">
				We cannot make that link on this deployment right now. Nothing has happened to your
				messages — they are where they were, and the link you opened them with still works.
				Try again later.
			</Note>
		</Card>
	{/if}

	{#if !noVault}
		<!-- `export_vault` is the vault's own file, and there is no vault to make
		     one from — the endpoint answers "There is no vault on this account
		     yet" with a 404, which is no kind of offer. -->
		<Card>
			<h2>A copy you keep yourself</h2>
			<Note>
				Everything in your vault as one file, any time, whether or not we are still here. It
				does not expire.
			</Note>
			<Button variant="quiet" href="/o/account/export" wide>Download everything</Button>
		</Card>
	{/if}

	<Card sunken>
		<h2>Getting back in</h2>
		<!-- "back to these" is about messages, and an account that has none of them
		     is not told about messages. -->
		<Note tone="quiet">
			This account is one of the two ways back {noVault ? 'in' : 'to these'}. The other is a
			code you keep yourself, which works from any mailbox you can still reach — worth writing
			down before you need it, not after.
		</Note>
		{#if data.justKept}
			<!--
				Said once, here, at the one moment it is obviously worth doing — and
				never again. DESIGN.md §13: nothing in this product nags.
			-->
			<Button variant="quiet" href="/o/account/code" wide>Make a recovery code</Button>
		{/if}
		<Button variant="quiet" href="/o/account" wide>Ways back in</Button>
	</Card>

	{#if !noVault}
		<!-- "The link you were sent" is a thing an account with no vault has never
		     had, so this closing sentence is not said to them either. -->
		<Note tone="quiet">
			On an Android phone, sign in to the app with this same address and they are all there,
			with no internet needed to read them again. There is no iPhone app yet, so this page is
			how you read them — and the link you were sent keeps working too.
		</Note>
	{/if}
</Screen>

<style>
	h2 {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: 1.125rem;
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}
</style>
