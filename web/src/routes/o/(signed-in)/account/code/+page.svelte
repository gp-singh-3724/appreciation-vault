<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	let copied = $state(false);
	let copyFailed = $state(false);
	let timer: ReturnType<typeof setTimeout> | undefined;

	/**
	 * The code is also rendered as selectable text, always. A clipboard API that
	 * quietly fails — insecure context, a permission prompt, an older browser —
	 * must never be the only way this leaves the screen, because there is no
	 * second chance to see it.
	 */
	async function copy(code: string) {
		try {
			await navigator.clipboard.writeText(code);
			copied = true;
			copyFailed = false;
		} catch {
			copied = false;
			copyFailed = true;
		}
		clearTimeout(timer);
		timer = setTimeout(() => (copied = false), 4000);
	}
</script>

<svelte:head>
	<title>Your recovery code · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o/account', label: 'Back to getting back in' }}
	eyebrow="Getting back in"
	title="A recovery code you keep"
	lede="Twenty-four characters that prove this vault is yours, from any mailbox, on any device, years from now."
>
	{#if form?.code}
		<Card>
			<p class="code">{form.code}</p>
			<div class="actions">
				<button class="copy" type="button" onclick={() => copy(form.code!)}>
					{copied ? 'Copied' : 'Copy the code'}
				</button>
			</div>
			{#if copyFailed}
				<Note tone="quiet">
					Copying did not work in this browser. Select the code above and copy it by hand.
				</Note>
			{/if}
		</Card>

		<Note tone="marked">
			Write it down now. This is the only time it will be shown. We keep only a fingerprint of
			it, so nobody — including us — can read it back to you.
		</Note>

		<Note tone="quiet">
			Paper in a drawer beats a note on the phone you might lose. Capital and lower case do not
			matter, and neither do the dashes.
		</Note>
	{:else}
		{#if data.schemaMissing}
			<Note tone="marked">
				Recovery codes are not switched on in this deployment yet. Nothing is wrong with your
				account.
			</Note>
		{:else if data.hasCode}
			<Card>
				<Note>
					You already have a code. It cannot be shown again, so if you are unsure where it is,
					make a new one — the old one stops working the moment the new one appears.
				</Note>
				<form method="POST" action="?/issue">
					<Button variant="quiet" type="submit" wide>Make a new code</Button>
				</form>
			</Card>
			<Card sunken>
				<Note tone="quiet">
					Turning it off leaves your mailbox as the only way back in. That is a real risk, not a
					theoretical one, and it is worth being sure.
				</Note>
				<form method="POST" action="?/revoke">
					<Button variant="plain" type="submit">Turn the recovery code off</Button>
				</form>
			</Card>
		{:else}
			<Card>
				<Note>
					You do not have one yet. It takes a moment, and it is the difference between a lost
					mailbox being annoying and being final.
				</Note>
				<form method="POST" action="?/issue">
					<Button variant="primary" type="submit" wide>Make my recovery code</Button>
				</form>
			</Card>
		{/if}

		{#if form?.revoked}
			<Note tone="quiet">
				The code is off. Your mailbox is now the only way back into this account.
			</Note>
		{/if}
		{#if form?.problem === 'unavailable'}
			<Note tone="marked">Recovery codes are not available in this deployment yet.</Note>
		{:else if form?.problem === 'refused'}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}
	{/if}

	<Note tone="quiet">
		What the code does: it proves the vault is yours. To use it, sign in with any address you can
		reach today, then redeem the code — this account becomes your old one, with everything in it.
	</Note>
	<Note tone="quiet">
		What the code is not: a key to your messages. It cannot decrypt anything on its own, and it
		is no use to anyone who does not also have it in their hands.
	</Note>
</Screen>

<style>
	/*
	 * Monospace and wide tracking, because this gets copied by hand off a screen
	 * onto paper. `user-select: all` makes one tap select the whole thing.
	 */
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

	.actions {
		display: flex;
		justify-content: flex-start;
	}

	.copy {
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
