<script lang="ts">
	/**
	 * Two people sign in here and they are not asking the same question.
	 *
	 * The organizer is asking what an account is for. The recipient — sent here
	 * by "Keep these in the app" on the reveal, sometimes minutes after reading
	 * what a dead parent wrote — is asking whether to hand an unknown maker her
	 * mother's words, and the organizer's screen answers a question she did not
	 * ask ("you only need an account to organise a collection") while leaving
	 * hers unanswered.
	 *
	 * `data.forClaim` comes from the return-to the guard has just remembered. The
	 * register for that branch is `AuthCopy.kt`'s: say what signing in ADDS, never
	 * what not signing in costs — the messages are already hers and already
	 * readable, and a sign-in screen that implies otherwise is the screen that
	 * makes somebody believe they have lost a dead parent's words.
	 */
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
	eyebrow={data.forClaim ? undefined : 'For the person collecting'}
	title={data.forClaim ? 'Sign in to keep them' : 'Sign in to set one up'}
	lede={data.forClaim
		? 'An address, and a link we send to it. It is what lets these messages be yours on an account instead of only on a link somebody sent you.'
		: 'You only need an account to organise a collection. The people you ask never do.'}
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

	{#if data.forClaim}
		<!--
			The two things a person deciding this is entitled to know, neither of
			which was said anywhere on the way in. The first was disclosed only in
			the `claimed_by_other` failure branch of the claim page, which most
			people never see; the second was not disclosed at all.
		-->
		<Note tone="quiet">
			The person who organised this can see which address claimed the vault. That is on purpose
			— they are the only one who can tell whether the link reached you or reached the wrong
			person — and it is the one address this product ever shows to anybody.
		</Note>
		<Note tone="quiet">
			Signing in does not take the link back. Anyone still holding it can still read what has
			already been revealed; what an account adds is a way in that does not depend on finding
			that message again.
		</Note>
		<Note tone="quiet">
			And you never have to do this at all. The link keeps working either way — this is a second
			way back to the same messages, not the way to them.
		</Note>
	{:else}
		<Note tone="quiet">
			Writing something for someone else needs no account at all — whoever sent you a link can
			just open it.
		</Note>
	{/if}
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
