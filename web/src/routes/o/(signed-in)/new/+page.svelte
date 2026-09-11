<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import { formatLocalDate, zonePlace } from '$lib/components/organizer/words';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	const problem = $derived(form?.problem);

	/*
	 * Two fields drive live copy on the page, so they are mirrored into state.
	 * Null means "untouched on this render", which lets a rejected submission
	 * come back with everything the organizer typed still in place — a form that
	 * empties itself is the fastest way to lose a paying customer.
	 */
	let typedName = $state<string | null>(null);
	let pickedZone = $state<string | null>(null);

	/* ── DOOR A ──────────────────────────────────────────────────────────────
	 *
	 * '' is "someone new", which is the default and is what every organizer who
	 * has never collected for anyone gets — the whole block below does not
	 * render for them, so there is nothing to choose and nothing to explain.
	 *
	 * A RADIO GROUP, NOT A SEARCH. The list is short by construction (it is the
	 * people this organizer has collected for), it arrives whole, and nothing on
	 * this page will ever accept a typed identifier for a person. That is the
	 * feature's security argument made visible: see the header of
	 * `+page.server.ts`.
	 */
	let pickedPersonId = $state<string | null>(null);
	const recipientPersonId = $derived(pickedPersonId ?? form?.values?.recipientPersonId ?? '');
	const chosen = $derived(
		data.pastRecipients.find((person) => person.personId === recipientPersonId) ?? null
	);

	const recipientName = $derived(
		chosen ? chosen.displayName : (typedName ?? form?.values?.recipientName ?? '')
	);
	const recipientTimezone = $derived(
		pickedZone ?? chosen?.timezone ?? form?.values?.recipientTimezone ?? data.suggestedTimezone
	);

	const name = $derived(recipientName.trim() || 'them');

	/**
	 * Picking a person also moves the zone under the organizer, because the zone
	 * that is right for them is the one already on their person row — and an
	 * organizer in London collecting again for a grandmother in Chennai must not
	 * have to remember that a second time. It stays editable below; this only
	 * changes the default, and only until the organizer touches the field.
	 */
	function choose(personId: string) {
		pickedPersonId = personId;
		pickedZone = null;
		typedName = null;
	}
</script>

<svelte:head>
	<title>Start a collection · Appreciation Vault</title>
</svelte:head>

<Screen
	back={{ href: '/o', label: 'Back' }}
	eyebrow="A new collection"
	title="Who is it for?"
	lede="Everything the people you ask will see comes from this. Their name is used in every prompt, so put it the way you would say it out loud."
>
	<form method="POST" class="form">
		<!--
			DOOR A. Absent entirely for a first-time organizer: there is nothing to
			choose between, and a disabled-looking "you have not collected for
			anyone yet" row would be the product keeping score of something.

			Everything about this block is a list of people this organizer has
			already collected for, arriving whole. No search field, no "enter an
			id", no way to name anybody else. See `+page.server.ts`.
		-->
		{#if data.pastRecipients.length > 0}
			<Card>
				<h2>Who is this one for?</h2>
				<p class="lede">
					You have collected for people here before. Choosing one of them means everything
					written this time joins what they already have, rather than starting again
					somewhere separate.
				</p>
				<div class="people" role="radiogroup" aria-label="Who this collection is for">
					{#each data.pastRecipients as person (person.personId)}
						<label class="person" class:picked={recipientPersonId === person.personId}>
							<input
								type="radio"
								name="recipientPersonId"
								value={person.personId}
								checked={recipientPersonId === person.personId}
								onchange={() => choose(person.personId)}
							/>
							<span>
								{person.displayName}
								{#if person.lastRevealLocalDate}
									<span class="sub">
										Last time: {formatLocalDate(person.lastRevealLocalDate)}
									</span>
								{/if}
							</span>
						</label>
					{/each}
					<label class="person" class:picked={recipientPersonId === ''}>
						<input
							type="radio"
							name="recipientPersonId"
							value=""
							checked={recipientPersonId === ''}
							onchange={() => choose('')}
						/>
						<span>
							Somebody else
							<span class="sub">Someone you have not collected for here before.</span>
						</span>
					</label>
				</div>

				{#if chosen}
					<!--
						THE ONE THING THE ORGANIZER MUST UNDERSTAND BEFORE THEY SEND ANY
						LINKS: these messages are not a separate keepsake. They land with
						the ones from last time, in the vault that person already holds.
						Said in the ordinary register, without the word "vault" doing the
						work on its own.
					-->
					<Note>
						This goes to {chosen.displayName} where the last one did. Everything written this
						time sits alongside what {chosen.displayName} already has, in the same place, and
						they do not have to keep or claim anything again.
					</Note>
					<Note tone="quiet">
						Nothing tells {chosen.displayName} that this exists until you send the link on the
						day, the same as the first time.
					</Note>
				{/if}

				{#if problem === 'no_such_recipient'}
					<Note tone="marked">
						That person is not on your list any more, so nothing was created. Pick somebody
						from the list above, or start one for somebody else.
					</Note>
				{/if}
			</Card>
		{/if}

		<Card>
			{#if chosen}
				<!--
					The name is not a field here. It is read off the person row that
					already exists, so a second collection can never rename somebody —
					and an organizer who typed "Amma" last year does not get asked to
					reproduce it.
				-->
				<Field
					id="recipientNameFixed"
					label="Their name"
					hint="Their name here already. Every prompt is written around it, exactly as it was last time."
				>
					<input id="recipientNameFixed" type="text" value={chosen.displayName} disabled />
				</Field>
			{:else}
				<Field
					id="recipientName"
					label="Their name"
					hint="Exactly as their friends say it. Every prompt is written around this name rather than around “them”."
					problem={problem === 'name'
						? 'A name is needed, and it has to be shorter than that.'
						: undefined}
				>
					<input
						id="recipientName"
						name="recipientName"
						type="text"
						maxlength="120"
						required
						autocomplete="off"
						value={recipientName}
						oninput={(event) => (typedName = event.currentTarget.value)}
					/>
				</Field>
			{/if}

			<Field
				id="occasion"
				label="The occasion"
				hint="Birthdays for now. The reveal is choreographed differently for other occasions, and those come later."
			>
				<select id="occasion" name="occasion">
					<option value="birthday">A birthday</option>
				</select>
			</Field>

			{#if !chosen}
				<Field
					id="photo"
					label="Their photo"
					hint="Not yet. Photo storage is not connected in this build, so this would go nowhere. It is here so you can see where it will live; you will be able to add one later without redoing anything."
				>
					<input id="photo" name="photo" type="file" accept="image/*" disabled />
				</Field>
			{/if}
		</Card>

		<Card>
			<Field
				id="recipientTimezone"
				label="Where {name} will be"
				hint="This decides when the reveal happens. It is their clock, not yours — if you are collecting for someone in another country, this is the field on this page that matters most."
				problem={problem === 'timezone' ? 'Pick somewhere from the list.' : undefined}
			>
				<select
					id="recipientTimezone"
					name="recipientTimezone"
					required
					value={recipientTimezone}
					onchange={(event) => (pickedZone = event.currentTarget.value)}
				>
					{#each data.timezones as zone (zone)}
						<option value={zone}>{zone.replace(/_/g, ' ')}</option>
					{/each}
				</select>
			</Field>

			<Field
				id="revealLocalDate"
				label="Their birthday"
				hint="The day it all arrives."
				problem={problem === 'reveal_date'
					? 'A date is needed.'
					: problem === 'reveal_passed'
						? 'That moment has already gone by where they are. The reveal has to be ahead of their clock, not yours.'
						: undefined}
			>
				<input
					id="revealLocalDate"
					name="revealLocalDate"
					type="date"
					required
					value={form?.values?.revealLocalDate ?? ''}
				/>
			</Field>

			<Field
				id="revealLocalTime"
				label="What time that morning"
				hint="Their local time. Early enough to be the first thing, late enough that they are awake."
				problem={problem === 'reveal_time' ? 'A time is needed.' : undefined}
			>
				<input
					id="revealLocalTime"
					name="revealLocalTime"
					type="time"
					required
					value={form?.values?.revealLocalTime ?? '09:00'}
				/>
			</Field>

			<Note tone="quiet">
				{name} sees them on their own clock in {zonePlace(recipientTimezone)}, wherever either of
				you happens to be that week.
			</Note>
		</Card>

		<Card>
			<Field
				id="deadlineLocalDate"
				label="Last day to write"
				hint="Optional, and it is for you rather than for them — the day you want to stop chasing people. Nobody is ever shown a countdown."
				problem={problem === 'deadline_after_reveal'
					? 'That needs to be on or before the day itself.'
					: undefined}
			>
				<input
					id="deadlineLocalDate"
					name="deadlineLocalDate"
					type="date"
					value={form?.values?.deadlineLocalDate ?? ''}
				/>
			</Field>

			<label class="checkbox">
				<input type="checkbox" name="surprise" checked={form?.values?.surprise !== ''} />
				<span>
					Keep it a surprise
					<span class="sub">
						They will not know this exists until the day. Turn it off if they already know.
					</span>
				</span>
			</label>
		</Card>

		{#if problem === 'not_available'}
			<Note tone="marked">
				This deployment cannot create collections yet — the database is missing the
				<code>create_collection</code> function. Nothing you typed was lost.
			</Note>
		{:else if problem === 'refused'}
			<Note tone="marked">
				The database would not accept that. Check the date and the place, and try again.
			</Note>
		{/if}

		<!--
			NOT "Make the link". This submit creates the collection; the link is
			minted on the next screen by its own POST, because the secret is returned
			exactly once and is never put in a redirect, a query string or a log
			(TECH.md §6). A button that named something it did not do was the one
			step of this flow the organizer could not trust.
		-->
		<Button variant="primary" type="submit" wide>Start the collection</Button>
	</form>
</Screen>

<style>
	.form {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-lg);
	}

	h2 {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: 1.125rem;
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	.lede {
		margin: 0;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.people {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-xs);
	}

	.person {
		display: flex;
		gap: var(--av-space-md);
		align-items: flex-start;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink);
		cursor: pointer;
		/* DESIGN.md §11 — content-sized, so 200% text grows the row. */
		padding: var(--av-space-md);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-row);
		background: var(--av-colour-surface-sunken);
	}

	.person.picked {
		border-color: var(--av-colour-accent-edge);
	}

	.person input {
		margin-top: 0.2em;
		width: 1.1em;
		height: 1.1em;
		accent-color: var(--av-colour-accent);
		flex-shrink: 0;
	}

	.person input:focus-visible {
		outline: 2px solid var(--av-colour-accent-edge);
		outline-offset: 2px;
	}

	.checkbox {
		display: flex;
		gap: var(--av-space-md);
		align-items: flex-start;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink);
		cursor: pointer;
	}

	.checkbox input {
		margin-top: 0.2em;
		width: 1.1em;
		height: 1.1em;
		accent-color: var(--av-colour-accent);
		flex-shrink: 0;
	}

	.sub {
		display: block;
		margin-top: var(--av-space-xxs);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-dim);
	}

	code {
		font-family: ui-monospace, monospace;
		font-size: 0.9em;
	}
</style>
