<script lang="ts">
	import type { ActionData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { form }: { form: ActionData } = $props();
</script>

<svelte:head>
	<title>Claim a vault · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o/account', label: 'Back to getting back in' }}
	eyebrow="Getting back in"
	title="Claim a vault made for you"
	lede="Somebody collected messages for you before you had an account here. The code they gave you moves that vault onto this account, permanently and only once."
>
	{#if form?.outcome === 'adopted'}
		<Card>
			<Note>It is yours. Everything written for you is on this account now.</Note>
			<Button variant="primary" href="/o" wide>Have a look</Button>
		</Card>
		<Note tone="quiet">
			Now is a good moment to make a recovery code, so that losing this mailbox one day is not
			the end of it.
		</Note>
		<Button variant="quiet" href="/o/account/code">Make a recovery code</Button>
	{:else if form?.outcome === 'already_yours'}
		<Card>
			<Note>That vault is already on this account.</Note>
			<Button variant="quiet" href="/o" wide>Have a look</Button>
		</Card>
	{:else}
		<Card>
			<form method="POST">
				<Field
					id="code"
					label="The handover code"
					hint="Capital and lower case do not matter, and neither do the dashes."
					problem={form?.outcome === 'no_such_code'
						? 'That code does not work. Check it, or ask for a new one.'
						: undefined}
				>
					<input
						id="code"
						name="code"
						type="text"
						autocomplete="off"
						autocapitalize="characters"
						spellcheck="false"
						placeholder="AVH-0000-0000-0000-0000-0000-0000"
						aria-describedby="code-hint"
					/>
				</Field>
				<Button variant="primary" type="submit" wide>Claim it</Button>
			</form>
		</Card>

		{#if form?.outcome === 'claimed_by_other'}
			<Note tone="marked">
				Somebody has already signed in to that vault, so this code cannot move it. If that was
				not you, the person who organised the collection can tell you what happened.
			</Note>
		{:else if form?.outcome === 'account_not_empty'}
			<Note tone="marked">
				This account already has a vault of its own with things in it, and joining two vaults
				together would mean merging two histories. We will not do that silently.
			</Note>
			<Note tone="quiet">
				Sign out, sign in with an address you have not used here before, and claim it from that
				account. The code has not been used up.
			</Note>
			<Button variant="quiet" href="/o/signout">Sign out</Button>
		{:else if form?.outcome === 'unavailable'}
			<Note tone="marked">
				Handovers are not switched on in this deployment yet. Nothing is wrong with your code.
			</Note>
		{:else if form?.outcome && form.outcome !== 'no_such_code'}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}

		<Note tone="quiet">
			A handover happens once. After it, the vault is yours and the code is dead — the person
			who gave it to you cannot take it back.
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
		letter-spacing: 0.06em;
		color: var(--av-colour-ink);
		background: var(--av-colour-surface-sunken);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-row);
		padding: var(--av-space-md);
		min-height: 2.75rem;
	}

	input:focus-visible {
		outline: 2px solid var(--av-colour-accent-edge);
		outline-offset: 2px;
	}
</style>
