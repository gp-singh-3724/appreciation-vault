<script lang="ts">
	/**
	 * Who the organizer asked — the other half of "see who has written, nudge
	 * who has not" (STRATEGY.md §4).
	 *
	 * IT LIVES IN THIS BROWSER AND NOWHERE ELSE, and that is a deliberate
	 * decision rather than a shortcut around the schema:
	 *
	 *  - There is no invitee table in FEATURES.md §3, because there is no
	 *    invitation. The link goes into a WhatsApp group and whoever is in the
	 *    group opens it; the product never learns who was asked. Adding a server
	 *    -side roster would mean storing a list of people who did nothing, keyed
	 *    to someone else's birthday, which is a much bigger privacy object than
	 *    anything else on this surface.
	 *  - It is the organizer's own scratch list, so it belongs on the
	 *    organizer's own machine.
	 *
	 * It is therefore per-device, and it says so on screen rather than
	 * pretending to sync. If a server-side roster is ever wanted, it needs a
	 * schema decision and a consent question, not a localStorage upgrade.
	 *
	 * NO COUNTS (DESIGN.md §13). The list is names, and the summary underneath
	 * is a sentence. There is no "4 of 9", there is no progress bar, and a name
	 * that has not written is never marked as missing, late or overdue — it is a
	 * person who has not got round to it.
	 */
	import { stillToWriteSentence } from './words';

	interface Props {
		collectionId: string;
		/** Names of people who have written, when the database will tell us. */
		writtenNames: readonly string[];
	}

	let { collectionId, writtenNames }: Props = $props();

	// Derived, not captured: navigating between two collections reuses this
	// component, and a key frozen at mount would show one organizer's list under
	// another collection.
	const key = $derived(`av.roster.${collectionId}`);

	let asked = $state<string[]>([]);
	let draft = $state('');
	let ready = $state(false);

	$effect(() => {
		// Guarded: a private window, cleared site data or a browser set to block
		// storage all throw here, and none of them is worth an error on screen.
		try {
			const stored = localStorage.getItem(key);
			asked = stored ? (JSON.parse(stored) as string[]) : [];
		} catch {
			asked = [];
		}
		ready = true;
	});

	function persist(next: string[]) {
		asked = next;
		try {
			localStorage.setItem(key, JSON.stringify(next));
		} catch {
			// Nothing to do and nothing worth saying. The list still works for
			// this visit.
		}
	}

	function add(event: SubmitEvent) {
		event.preventDefault();
		const name = draft.trim();
		if (!name) return;
		if (asked.some((existing) => existing.toLowerCase() === name.toLowerCase())) {
			draft = '';
			return;
		}
		persist([...asked, name]);
		draft = '';
	}

	function remove(name: string) {
		persist(asked.filter((existing) => existing !== name));
	}

	/**
	 * A first-name, case-insensitive match. Deliberately generous: this list is
	 * a memory aid, and a false match costs a reminder that was not needed while
	 * a false miss costs a message.
	 */
	function hasWritten(name: string): boolean {
		const first = name.trim().toLowerCase().split(/\s+/)[0];
		return writtenNames.some((written) => written.trim().toLowerCase().split(/\s+/)[0] === first);
	}

	const outstanding = $derived(asked.filter((name) => !hasWritten(name)));
</script>

<div class="roster">
	{#if ready && asked.length > 0}
		<ul>
			{#each asked as name (name)}
				<li class:written={hasWritten(name)}>
					<span class="name">{name}</span>
					<span class="state">{hasWritten(name) ? 'has written' : 'not yet'}</span>
					<button type="button" onclick={() => remove(name)} aria-label="Remove {name}">
						Remove
					</button>
				</li>
			{/each}
		</ul>

		{#if outstanding.length > 0}
			<p class="summary">{stillToWriteSentence(outstanding)}</p>
		{:else}
			<p class="summary">Everyone on your list has written.</p>
		{/if}
	{/if}

	<form onsubmit={add}>
		<label for="roster-name">Add someone you asked</label>
		<div class="add">
			<input
				id="roster-name"
				type="text"
				bind:value={draft}
				autocomplete="off"
				placeholder="A first name is enough"
			/>
			<button type="submit">Add</button>
		</div>
	</form>

	<p class="caveat">
		This list is only on this device — it is your own note to yourself, and nobody else ever sees
		it.
	</p>
</div>

<style>
	.roster {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-md);
	}

	ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: var(--av-space-xs);
	}

	li {
		display: flex;
		align-items: baseline;
		gap: var(--av-space-md);
		padding: var(--av-space-sm) 0;
		border-bottom: 1px solid var(--av-colour-edge-subtle);
	}

	.name {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		color: var(--av-colour-ink);
		flex-grow: 1;
	}

	/* Said in words, never marked with a tick, a dot or a colour. */
	.state {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-dim);
	}

	.written .name {
		color: var(--av-colour-ink-muted);
	}

	li button {
		background: none;
		border: none;
		padding: 0;
		cursor: pointer;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-dim);
	}

	li button:hover,
	li button:focus-visible {
		color: var(--av-colour-ink-muted);
	}

	.summary {
		margin: 0;
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	form label {
		display: block;
		margin-bottom: var(--av-space-sm);
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		color: var(--av-colour-ink-muted);
	}

	.add {
		display: flex;
		gap: var(--av-space-base);
	}

	.add input {
		flex-grow: 1;
		min-height: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-space-lg);
		border-radius: var(--av-radius-input);
		border: 1px solid var(--av-colour-edge);
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		font-family: var(--av-type-prose-input-family);
		font-size: var(--av-type-prose-input-size);
	}

	.add button {
		min-height: var(--av-layout-control-height);
		padding: 0 var(--av-space-xl);
		border-radius: var(--av-radius-pill);
		border: 1px solid var(--av-colour-accent-edge);
		background: none;
		cursor: pointer;
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		color: var(--av-colour-accent-emphasis);
	}

	.caveat {
		margin: 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
