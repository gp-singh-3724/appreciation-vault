<script lang="ts">
	import type { ActionData, PageData } from './$types';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Field from '$lib/components/organizer/Field.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';
	import { zonePlace } from '$lib/components/organizer/words';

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

	const recipientName = $derived(typedName ?? form?.values?.recipientName ?? '');
	const recipientTimezone = $derived(
		pickedZone ?? form?.values?.recipientTimezone ?? data.suggestedTimezone
	);

	const name = $derived(recipientName.trim() || 'them');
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
		<Card>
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

			<Field
				id="occasion"
				label="The occasion"
				hint="Birthdays for now. The reveal is choreographed differently for other occasions, and those come later."
			>
				<select id="occasion" name="occasion">
					<option value="birthday">A birthday</option>
				</select>
			</Field>

			<Field
				id="photo"
				label="Their photo"
				hint="Not yet. Photo storage is not connected in this build, so this would go nowhere. It is here so you can see where it will live; you will be able to add one later without redoing anything."
			>
				<input id="photo" name="photo" type="file" accept="image/*" disabled />
			</Field>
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
				problem={problem === 'reveal_date' ? 'A date is needed.' : undefined}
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

		<Button variant="primary" type="submit" wide>Make the link</Button>
	</form>
</Screen>

<style>
	.form {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-lg);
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
