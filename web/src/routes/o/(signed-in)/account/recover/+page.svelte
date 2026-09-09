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
	<title>Redeem a recovery code · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o/account', label: 'Back to getting back in' }}
	eyebrow="Getting back in"
	title="Redeem a recovery code"
	lede="You are signed in with an address you can reach today. The code below tells us which vault is yours, and this account becomes that one."
>
	{#if form?.outcome === 'adopted'}
		<Card>
			<Note>Done. Your vault is on this account now, exactly as you left it.</Note>
			<Button variant="primary" href="/o" wide>Go to your collections</Button>
		</Card>
		<Note tone="quiet">
			That code is spent. Make a new one whenever you like — the old address no longer opens
			this account.
		</Note>
		<Button variant="quiet" href="/o/account/code">Make a new recovery code</Button>
	{:else if form?.outcome === 'already_yours'}
		<Card>
			<Note>That is already this account. Nothing needed doing.</Note>
			<Button variant="quiet" href="/o" wide>Go to your collections</Button>
		</Card>
	{:else}
		<Card>
			<form method="POST">
				<Field
					id="code"
					label="Your recovery code"
					hint="Capital and lower case do not matter, and neither do the dashes."
					problem={form?.outcome === 'no_such_code'
						? 'That code does not work. Check it and try again.'
						: undefined}
				>
					<input
						id="code"
						name="code"
						type="text"
						autocomplete="off"
						autocapitalize="characters"
						spellcheck="false"
						inputmode="text"
						placeholder="AVR-0000-0000-0000-0000-0000-0000"
						aria-describedby="code-hint"
					/>
				</Field>
				<Button variant="primary" type="submit" wide>Bring my vault to this account</Button>
			</form>
		</Card>

		{#if form?.outcome === 'account_not_empty'}
			<!--
				The one refusal that needs a real explanation rather than an
				apology. Merging two vaults is destructive and irreversible, and
				this product's whole promise is that nothing is lost — so it
				refuses, and says why, and says what to do instead.
			-->
			<Note tone="marked">
				This account already has a vault of its own with things in it, so bringing a second one
				in would mean merging two histories together. We will not do that silently.
			</Note>
			<Note tone="quiet">
				Sign out, then sign in with an address you have not used here before, and redeem the
				code from that account. Your code has not been used up — it still works.
			</Note>
			<Button variant="quiet" href="/o/signout">Sign out</Button>
		{:else if form?.outcome === 'unavailable'}
			<Note tone="marked">
				Recovery codes are not switched on in this deployment yet. Nothing is wrong with your
				code.
			</Note>
		{:else if form?.outcome && form.outcome !== 'no_such_code'}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}

		<Note tone="quiet">
			A wrong code, a code that has already been used and a code that was replaced all say the
			same thing here, on purpose. Nothing on this page will tell anyone whether an account
			exists.
		</Note>
		<Note tone="quiet">
			Getting it wrong costs nothing: a refused code is not used up.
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
		/* DESIGN.md §11 — content-sized. No fixed height, so 200% text grows it. */
		min-height: 2.75rem;
	}

	input:focus-visible {
		outline: 2px solid var(--av-colour-accent-edge);
		outline-offset: 2px;
	}
</style>
