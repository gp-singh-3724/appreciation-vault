<script lang="ts">
	/**
	 * The claim. This is the screen where a person who has just read what their
	 * family wrote about them decides whether to hand an unknown maker their
	 * mother's words — so it is written to the RECIPIENT, and the account
	 * mechanics that surround it are not allowed to borrow the page.
	 *
	 * ── WHY THE EYEBROW AND THE BACK LINK DISAPPEAR ──
	 *
	 * "Getting back in" and "Back to getting back in" are true for a returning
	 * organizer who navigated here from /o/account, and nonsense for the person
	 * who arrived from the reveal: they are not getting BACK into anything, they
	 * have never been here before, and the link they would be sent "back" to is
	 * somebody else's admin page. `arrivedWithLink` is exactly the first-time
	 * claimant — a well-shaped reveal secret came with the request — so the
	 * chrome that belongs to the other route is dropped for them.
	 */
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import { capitalise, inWords } from '$lib/components/organizer/words';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	/** The recipient, arriving from the reveal with the link in her hand. */
	const firstTime = $derived(data.arrivedWithLink);

	/**
	 * How many messages the join would move, as a WORD (DESIGN.md §13: a number
	 * turns love into a score). `ActionData` is the union of every action return
	 * on this route, and the failures carry an `outcome` typed `string`, so the
	 * outcome check alone does not narrow `itemCount` — hence the fallback, which
	 * `join_offered` can never actually reach (the server refuses a zero-item
	 * join as `nothing_to_join` before it ever offers one).
	 */
	const joinCount = $derived(form?.itemCount ?? 0);
</script>

<svelte:head>
	<title>Keep these in the app · Appreciation Vault</title>
</svelte:head>

<Screen
	back={firstTime ? undefined : { href: '/o/account', label: 'Back to getting back in' }}
	eyebrow={firstTime ? undefined : 'Getting back in'}
	title="Keep these in the app"
	lede="Somebody collected messages for you before you had an account here. The link you opened them with is what proves they are yours. This moves that vault onto this account, permanently and only once."
>
	{#if form?.outcome === 'already_yours'}
		<Card>
			<Note>That vault is already on this account.</Note>
			<Button variant="quiet" href="/o/account/claim/vault" wide>Open your messages</Button>
		</Card>
	{:else if form?.outcome === 'join_offered'}
		<!--
			DOOR B — THE OFFER, AND IT IS ONLY EVER AN OFFER.

			This is where the dead end used to be. `claim_vault` refuses (AV004)
			when the signed-in account already holds a vault, and the page used to
			answer that with "sign out, sign in with an address you have not used
			here before" — an instruction that was wrong for every organizer, every
			self-seeder and everyone claiming a second year, which is to say for the
			people most likely to be standing here.

			The preview behind this screen moved nothing and spent nothing, so the
			alternative on this page — closing the tab — costs exactly nothing and
			the link stays as usable as it was. That is said out loud below, because
			a person deciding whether to merge two vaults of their own messages is
			entitled to know that not deciding is free.

			The button posts to a SECOND action. Nothing joins on a load, and nothing
			joins as a consequence of the claim the person already pressed.
		-->
		<Card>
			<Note>
				{joinCount === 1
					? 'One message was collected for you, in a collection of its own.'
					: `${capitalise(inWords(joinCount))} messages were collected for you, in a collection of their own.`}
				This account already has a vault, so they can be added to it — the messages you
				already have stay exactly where they are.
			</Note>
			<form method="POST" action="?/join">
				{#if form.needsCode}
					<!--
						The code is asked for again rather than echoed into a hidden
						field: a code somebody typed is not in this HTML and is not
						going to be put there (see `+page.server.ts`). Re-presenting it
						is also the second deliberate act this offer is required to be.
					-->
					<Field
						id="join-code"
						label="Your link, or a handover code, once more"
						hint="The same one you just used. We do not keep it on the page between steps."
					>
						<input
							id="join-code"
							name="code"
							type="text"
							autocomplete="off"
							autocapitalize="off"
							spellcheck="false"
						/>
					</Field>
				{/if}
				<Button variant="primary" type="submit" wide>Add them to my vault</Button>
			</form>
		</Card>
		<Note tone="quiet">
			Nothing has moved yet, and the link has not been used up. If you close this page now,
			everything stays exactly where it is and you can open the link again whenever you like.
		</Note>
		<Note tone="quiet">
			If you do add them, it is recorded — which collection moved, and from where — so it can be
			undone if it turns out to have been the wrong thing.
		</Note>
	{:else}
		<Card>
			<!--
				No `action`: the form posts to the URL it is on, query string
				included, so a secret that arrived with the page is read by the
				action from there and is never written into this HTML.
			-->
			<form method="POST">
				{#if firstTime}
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
		{:else if form?.outcome === 'nothing_to_join'}
			<!--
				The link is good and it names a collection with nothing in it — every
				message was withdrawn, or none was ever written. Not a failure of the
				link, and told as what it is.
			-->
			<Note tone="marked">
				That link works, but there is nothing in that collection to add. Nothing has changed,
				and the link has not been used up.
			</Note>
		{:else if form?.outcome === 'account_not_empty' || form?.outcome === 'reseal_unconfigured' || form?.outcome === 'reseal_failed'}
			<!--
				NOT THE OLD DEAD END. The sentence that used to live here — "sign out,
				sign in with an address you have not used here before" — was the
				product telling an organizer, a self-seeder or a second-year recipient
				to make a second account, and it is gone: an account that already has
				a vault is now offered the join above.

				What is left is the case where the join could not be PREPARED: this
				deployment still has the pre-Door-B database, or a sealed body could
				not be reopened for the move. Both mean the same thing to the person
				in front of it, and it is the thing they need to hear first — nothing
				moved, and the link is still theirs to use.
			-->
			<Note tone="marked">
				We could not do that right now, and so we did not do any of it. Nothing has moved,
				nothing has changed, and your link has not been used up.
			</Note>
			<Note tone="quiet">Try again in a little while. Everything is where you left it.</Note>
		{:else if form?.outcome === 'no_such_code' && firstTime}
			<Note tone="marked">
				That link does not work any more. The person who organised the collection may have
				stopped it — ask them for a new one.
			</Note>
		{:else if form?.outcome && form.outcome !== 'no_such_code'}
			<Note tone="marked">That did not work. Try again in a moment.</Note>
		{/if}

		<!--
			What "yours" does and does not mean. The old sentence said the link can
			never move the vault to anyone else "not even the person who sent it",
			which is true of MOVING and was read as true of reading — and the only
			place the read half was stated was the `claimed_by_other` failure
			branch, which most people never see.
		-->
		<Note tone="quiet">
			This happens once. After it, the vault is yours, on this account, and the link can never
			move it to anyone else — not even the person who sent it.
		</Note>
		<!--
			WHO SEES WHAT, SAID ON THE PAGE WHERE THE BUTTON IS. This sentence also
			lives on /o/signin's claim branch, which is the right place for someone
			who has to sign in first — but a person who is ALREADY signed in never
			passes through it, and arrives here at the "Keep them here" button
			having been told nothing. It was otherwise disclosed only in the
			`claimed_by_other` failure branch above, which most people never see.
			Duplicated on purpose: the paired read-disclosure below is duplicated
			the same way, and neither path may be the one that goes unsaid.
		-->
		<Note tone="quiet">
			The person who organised this can see which address claimed the vault. That is on purpose
			— they are the only one who can tell whether the link reached you or reached the wrong
			person — and it is the one address this product ever shows to anybody.
		</Note>
		<Note tone="quiet">
			What it does not do is take the link back. Anyone still holding it can still open and read
			what has already been revealed, the same as you can. We would rather you knew that than
			found it out later; if the link went somewhere you would rather it had not, the person who
			organised this can stop it working.
		</Note>
		<Note tone="quiet">
			On an Android phone, sign in to the app with this same address and everything is there. On
			an iPhone there is no app yet, so you read them in the browser — that page is yours from
			this account, and it does not expire.
		</Note>

		<!--
			The three sentences that answer the question this page is actually
			asking. They existed, accurately, on /o/account — which a recipient
			reaches by accident if at all. TECH.md §6 is explicit about the form the
			middle one may take: "With KMS-held keys the claim is 'we don't read
			your messages,' not 'we can't.'" The weaker, true sentence, said where
			the question is being asked.
		-->
		<Card sunken>
			<h2>Before you do</h2>
			<Note tone="quiet">
				Your messages are encrypted where they are stored, with keys we hold. That is what
				makes it possible to hand them back to you after a lost phone, and it is also why the
				honest sentence is <em>we do not read them</em> rather than <em>we cannot</em>.
				Nothing here analyses what anyone wrote, and no message goes into any log.
			</Note>
			<Note tone="quiet">
				And you can take a copy of everything as one file, whenever you like — including the day
				you decide you would rather not have an account here at all. The words in it are yours
				to keep. Where a message is encrypted in storage it is still encrypted in that file,
				and reading it back needs the key we hold; we would rather tell you that now than have
				you find out on the day it matters.
			</Note>
		</Card>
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

	em {
		font-style: italic;
		color: var(--av-colour-ink);
	}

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
