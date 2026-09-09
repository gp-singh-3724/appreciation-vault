<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	let copied = $state(false);
	let timer: ReturnType<typeof setTimeout> | undefined;

	async function copy(code: string) {
		try {
			await navigator.clipboard.writeText(code);
			copied = true;
		} catch {
			copied = false;
		}
		clearTimeout(timer);
		timer = setTimeout(() => (copied = false), 4000);
	}
</script>

<svelte:head>
	<title>Hand a vault over · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o/account', label: 'Back to getting back in' }}
	eyebrow="Getting back in"
	title="Hand a vault over"
	lede="When you started a collection, a vault was made for the person it is for — even though they had never heard of any of this. This is how they take it."
>
	{#if form?.outcome === 'issued'}
		<Card>
			<Note>
				This is {form.recipientName || 'their'}'s handover code. Give it to them however you
				already talk to them.
			</Note>
			<p class="code">{form.code}</p>
			<button class="copy" type="button" onclick={() => copy(form.code!)}>
				{copied ? 'Copied' : 'Copy the code'}
			</button>
		</Card>
		<Note tone="marked">
			Shown once. We keep only a fingerprint of it, so it cannot be read back to you — if it goes
			missing, make another and the old one stops working.
		</Note>
		<Note tone="quiet">
			Tell them to sign in here with any address they use, then go to “I have a handover code”.
			After that the vault is theirs and you cannot take it back — which is the point.
		</Note>
	{:else}
		{#if data.collections.length === 0}
			<Card>
				<Note>You have not started a collection yet, so there is nothing to hand over.</Note>
				<Button variant="quiet" href="/o/new" wide>Start one</Button>
			</Card>
		{:else}
			<Note tone="quiet">
				Pick who you are handing over to. If they have already signed in, their vault is
				theirs and this will say so.
			</Note>
			{#each data.collections as collection (collection.id)}
				<Card sunken>
					<p class="who">{collection.recipientName}</p>
					<form method="POST">
						<input type="hidden" name="collectionId" value={collection.id} />
						<input type="hidden" name="recipientName" value={collection.recipientName} />
						<Button variant="quiet" type="submit">Make a handover code</Button>
					</form>
				</Card>
			{/each}
		{/if}

		{#if form?.outcome === 'already_has_account'}
			<Note tone="marked">
				{form.recipientName || 'They'} already signed in and the vault is theirs. Nothing to
				hand over, and nothing you can do from here — which is how it should be.
			</Note>
		{:else if form?.outcome === 'unavailable'}
			<Note tone="marked">Handovers are not switched on in this deployment yet.</Note>
		{:else if form?.outcome === 'refused'}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}
	{/if}

	<Note tone="quiet">
		A handover code is not a way into anything of yours. It moves one vault, once, to whoever
		redeems it — so treat it like the collection link: share it with the person, not with a group.
	</Note>
</Screen>

<style>
	.who {
		margin: 0;
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink);
	}

	.code {
		margin: 0;
		font-family: ui-monospace, 'SF Mono', 'Menlo', 'Consolas', monospace;
		font-size: 1.0625rem;
		line-height: 1.7;
		letter-spacing: 0.08em;
		color: var(--av-colour-ink);
		word-break: break-all;
		user-select: all;
	}

	.copy {
		align-self: flex-start;
		appearance: none;
		background: none;
		border: none;
		padding: 0;
		cursor: pointer;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-decoration: underline;
		text-underline-offset: 0.2em;
	}

	.copy:hover,
	.copy:focus-visible {
		color: var(--av-colour-ink);
	}
</style>
