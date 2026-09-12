<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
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
	<title>{m.organizer_signin_sign_in_appreciation_vault()}</title>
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
			{m.organizer_signin_we_could_not_finish_setting()}
		</Note>
	{/if}

	{#if data.sent}
		<Note tone="marked">
			{m.organizer_signin_if_that_address_can_receive()}
		</Note>
	{/if}

	<Card>
		{#if data.google}
			<form method="POST" action="?/google">
				<Button variant="primary" type="submit" wide>{m.organizer_signin_continue_with_google()}</Button>
			</form>
			<p class="or">or</p>
		{/if}

		<form method="POST" action="?/email" class="email">
			<Field
				id="email"
				label={m.organizer_signin_label_your_email()}
				hint={m.organizer_signin_hint_we_send_a_link_there()}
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
				{m.organizer_signin_send_me_a_link()}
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
			{m.organizer_signin_the_person_who_organised_this()}
		</Note>
		<Note tone="quiet">
			{m.organizer_signin_signing_in_does_not_take()}
		</Note>
		<Note tone="quiet">
			{m.organizer_signin_and_you_never_have_to()}
		</Note>
	{:else}
		<Note tone="quiet">
			{m.organizer_signin_writing_something_for_someone_else()}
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
