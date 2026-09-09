<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	const problem = $derived(
		form?.problem === 'email_shape'
			? 'That does not look like an email address.'
			: form?.problem === 'rate_limited'
				? 'That was quick. Give it a minute and try again.'
				: form?.problem === 'unconfigured'
					? 'This deployment has no database configured yet.'
					: form?.problem
						? 'That did not work. Try again in a moment.'
						: undefined
	);
</script>

<svelte:head>
	<title>Sign in · Appreciation Vault</title>
</svelte:head>

<Screen
	eyebrow="For the person collecting"
	title="Sign in to set one up"
	lede="You only need an account to organise a collection. The people you ask never do."
>
	{#if data.again}
		<Note tone="marked">
			We could not finish setting your account up last time. Signing in again will do it.
		</Note>
	{/if}

	{#if data.sent}
		<Note tone="marked">
			If that address can receive mail, a link is on its way. Open it on this device.
		</Note>
	{/if}

	<Card>
		{#if data.google}
			<form method="POST" action="?/google">
				<Button variant="primary" type="submit" wide>Continue with Google</Button>
			</form>
			<p class="or">or</p>
		{/if}

		<form method="POST" action="?/email" class="email">
			<Field
				id="email"
				label="Your email"
				hint="We send a link. There is no password to remember or lose."
				{problem}
			>
				<input
					id="email"
					name="email"
					type="email"
					autocomplete="email"
					required
					inputmode="email"
					aria-describedby={problem ? 'email-problem' : 'email-hint'}
				/>
			</Field>
			<Button variant={data.google ? 'quiet' : 'primary'} type="submit" wide>
				Send me a link
			</Button>
		</form>
	</Card>

	<Note tone="quiet">
		Writing something for someone else needs no account at all — whoever sent you a link can
		just open it.
	</Note>
</Screen>

<style>
	.or {
		margin: 0;
		text-align: center;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-dim);
	}

	.email {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-lg);
	}
</style>
