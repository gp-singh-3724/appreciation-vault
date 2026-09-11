<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data, form }: { data: PageData; form: ActionData } = $props();
</script>

<svelte:head>
	<title>Keep these in the app · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o/account', label: 'Back to getting back in' }}
	eyebrow="Getting back in"
	title="Keep these in the app"
	lede="Somebody collected messages for you before you had an account here. The link you opened them with is what proves they are yours. This moves that vault onto this account, permanently and only once."
>
	{#if form?.outcome === 'already_yours'}
		<Card>
			<Note>That vault is already on this account.</Note>
			<Button variant="quiet" href="/o" wide>Have a look</Button>
		</Card>
	{:else}
		<Card>
			<!--
				No `action`: the form posts to the URL it is on, query string
				included, so a secret that arrived with the page is read by the
				action from there and is never written into this HTML.
			-->
			<form method="POST">
				{#if data.arrivedWithLink}
					<Note>
						Your link came with you. One tap, and everything written for you is on this
						account.
					</Note>
					<Button variant="primary" type="submit" wide>Keep them here</Button>
				{:else}
					<Field
						id="code"
						label="Your link, or a handover code"
						hint="Paste the link you opened the messages with. If the person who organised it gave you a code instead, that works here too — capitals and dashes do not matter."
						problem={form?.outcome === 'no_such_code'
							? 'That does not work. Check it, or ask the person who organised the collection for a new one.'
							: undefined}
					>
						<input
							id="code"
							name="code"
							type="text"
							autocomplete="off"
							autocapitalize="off"
							spellcheck="false"
							aria-describedby="code-hint"
						/>
					</Field>
					<Button variant="primary" type="submit" wide>Keep them here</Button>
				{/if}
			</form>
		</Card>

		{#if form?.outcome === 'claimed_by_other'}
			<Note tone="marked">
				Somebody has already signed in to that vault, so this link cannot move it. If that was
				not you, the person who organised the collection can see who it was, and can tell you
				what happened.
			</Note>
		{:else if form?.outcome === 'account_not_empty'}
			<Note tone="marked">
				This account already has a vault of its own with things in it, and joining two vaults
				together would mean merging two histories. We will not do that silently.
			</Note>
			<Note tone="quiet">
				Sign out, sign in with an address you have not used here before, and open the link again
				from that account. The link has not been used up.
			</Note>
			<Button variant="quiet" href="/o/signout">Sign out</Button>
		{:else if form?.outcome === 'no_such_code' && data.arrivedWithLink}
			<Note tone="marked">
				That link does not work any more. The person who organised the collection may have
				stopped it — ask them for a new one.
			</Note>
		{:else if form?.outcome && form.outcome !== 'no_such_code'}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}

		<Note tone="quiet">
			This happens once. After it, the vault is yours, on this account, and the link can never
			move it to anyone else — not even the person who sent it. Then sign in to the app with
			the same address, and everything is there.
		</Note>
	{/if}
</Screen>

<style>
	form {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-md);
	}

	input {
		width: 100%;
		box-sizing: border-box;
		font-family: ui-monospace, 'SF Mono', 'Menlo', 'Consolas', monospace;
		font-size: 1rem;
		line-height: 1.6;
		letter-spacing: 0.02em;
		color: var(--av-colour-ink);
		background: var(--av-colour-surface-sunken);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-row);
		padding: var(--av-space-md);
		/* DESIGN.md §11 — content-sized. No fixed height, so 200% text grows it. */
		min-height: 2.75rem;
	}

	input:focus-visible {
		outline: 2px solid var(--av-colour-accent-edge);
		outline-offset: 2px;
	}
</style>
