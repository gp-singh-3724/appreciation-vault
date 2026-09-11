<script lang="ts">
	import type { PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data }: { data: PageData } = $props();

	const factors = $derived(data.factors);
</script>

<svelte:head>
	<title>Getting back in · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o', label: 'Back to your collections' }}
	eyebrow="Your account"
	title="Getting back in"
	lede="Two separate ways in, so that losing one of them is inconvenient rather than final. Below is exactly what each one covers, including what it does not."
>

	<!--
		One: the mailbox. Stated first because it is the one everybody already
		has, and its limitation is the one everybody underestimates.
	-->
	<Card>
		<h2>A link sent to your mailbox</h2>
		{#if factors?.hasEmail}
			<Note>
				This is set up. Ask for a sign-in link and open it from the mailbox you signed in with,
				on any device.
			</Note>
		{:else}
			<Note>
				There is no address on this account, so sign-in links have nowhere to go. Sign in once
				with an email address to fix that.
			</Note>
		{/if}
		<Note tone="quiet">
			What it cannot do: get you back in if that mailbox is gone. A work address after you leave
			the job, a provider that closes, a number you no longer have. If the mailbox goes, this
			way in goes with it — which is the whole reason for the second one.
		</Note>
	</Card>

	<!--
		Two: the code. The load-bearing one, and the one that has to be set up
		BEFORE it is needed — which is the only reason this screen exists at all.
	-->
	<Card>
		<h2>A recovery code you keep</h2>
		{#if factors?.hasRecoveryCode}
			<Note>
				You have one. It works from any mailbox you can reach — the code is what proves the
				vault is yours, not the address.
			</Note>
			<Note tone="quiet">
				If you are not sure where you put it, replace it. Making a new one is free and
				immediate; the old one stops working the moment the new one appears.
			</Note>
			<Button variant="quiet" href="/o/account/code" wide>Replace the code</Button>
		{:else}
			<Note>
				You do not have one yet. It is twenty-four characters, shown once, and it is the only
				thing that gets you back in if you lose access to your mailbox.
			</Note>
			<Note tone="quiet">
				Two minutes now. Write it on paper and put it wherever you keep things you would be
				sorry to lose.
			</Note>
			<Button variant="primary" href="/o/account/code" wide>Make a recovery code</Button>
		{/if}
		<Note tone="quiet">
			What it cannot do: be shown to you again. We keep only a fingerprint of it, so nobody —
			including us — can read it back to you. A lost code is replaced, never recovered.
		</Note>
	</Card>

	<!--
		The honest sentence. STRATEGY.md §6 traded E2EE for durability, and
		TECH.md §6 is explicit about what may and may not be claimed as a result:
		"With KMS-held keys the claim is 'we don't read your messages,' not 'we
		can't.' Only E2EE buys the second sentence."
		This is the page where a person is most likely to ask, so it is answered
		here, in the weaker and true form.
	-->
	<Card>
		<h2>Why we can give your vault back at all</h2>
		<Note>
			Your messages are encrypted where they are stored, with keys we hold. That is what makes
			it possible to hand your vault back after you have lost every device and every password.
		</Note>
		<Note>
			So the honest sentence is: <em>we do not read your messages.</em> Not
			<em>we cannot.</em> Nothing here analyses what anyone wrote, and nothing about it goes into
			any log — but the difference between those two sentences is real, and we would rather you
			heard it from us.
		</Note>
		<Note tone="quiet">
			We chose it deliberately. The alternative makes a lost phone into permanently lost
			messages, including from people who are no longer here to write them again.
		</Note>
	</Card>

	<!--
		The copy that does not depend on us being here at all — with the one
		caveat that is currently true stated rather than glossed.

		STRATEGY.md §4 promises a file that needs no account to open, and for a
		vault that has not been sealed that is exactly what arrives. Once 0006 has
		resealed a vault, the message bodies in that file are ciphertext this app
		cannot open (export/+server.ts, at length, including where the seam is and
		why the web app must not hold the key that would close it). Promising the
		unqualified sentence anyway would be the same failure as "we cannot read
		your messages" two cards above: a sentence that is nicer than the truth.

		Three branches, no counter (DESIGN.md §13). The middle case is the one
		worth reading; the third is "we could not tell", and it promises nothing.
	-->
	<Card>
		<h2>A copy you keep yourself</h2>
		{#if data.exportSealed === false}
			<Note>
				Everything in your vault, as one file, any time. It needs no account to open and it
				does not expire.
			</Note>
		{:else if data.exportSealed === true}
			<Note>
				Everything in your vault, as one file, any time. It does not expire.
			</Note>
			<Note tone="marked">
				One thing to know before you rely on it. Some of your messages are encrypted where
				they are stored, and they are still encrypted inside this file — reading those back
				needs the key, and we hold the key. So for those, the file is a copy of your vault
				but not yet a substitute for us. We would rather say that now than have you find out
				on the day it matters.
			</Note>
		{:else}
			<Note>
				Everything in your vault, as one file, any time. It does not expire.
			</Note>
		{/if}
		<Button variant="quiet" href="/o/account/export" wide>Download everything</Button>
	</Card>

	<!-- The two doors in. Both are ordinary pages, reachable while signed in. -->
	<Card sunken>
		<h2>Coming back, or being handed a vault</h2>
		<Note tone="quiet">
			If you are signed in with a new address and have a recovery code for an older account,
			redeem it and this account becomes that one.
		</Note>
		<Button variant="quiet" href="/o/account/recover" wide>I have a recovery code</Button>
		<Note tone="quiet">
			If somebody collected messages for you, the link you opened them with brings them into the
			app on this account. A handover code from the person who organised it does the same.
		</Note>
		<Button variant="quiet" href="/o/account/claim" wide>Keep these in the app</Button>
		<!--
			And once they are on the account, the account has to be a way BACK to
			them — otherwise a recipient's only hold on them is still the link
			somebody sent her months ago. The page behind this mints the web
			reader's token from the session.
		-->
		<Note tone="quiet">
			If that has already happened, you can read them in the browser from here — on any phone,
			with no app.
		</Note>
		<Button variant="quiet" href="/o/account/claim/vault" wide>Open your messages</Button>
		<Note tone="quiet">
			And if you organised a collection and the person it is for has lost their link, you can
			give them a code instead.
		</Note>
		<Button variant="quiet" href="/o/account/handover" wide>Make a handover code</Button>
	</Card>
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

	em {
		font-style: italic;
		color: var(--av-colour-ink);
	}
</style>
