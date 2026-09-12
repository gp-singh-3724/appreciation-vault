<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	/**
	 * The organizer shell. Deliberately almost nothing: a way home, a way out,
	 * and the page.
	 *
	 * DESIGN.md §13 — no feed, no activity stream, no notification badge, no red
	 * dot. There is no navigation bar here because there is nowhere else to go:
	 * an organizer has collections, and each collection has its own screens.
	 */
	import type { Snippet } from 'svelte';
	import type { LayoutData } from './$types';
	import Note from '$lib/components/organizer/Note.svelte';

	let { data, children }: { data: LayoutData; children: Snippet } = $props();
</script>

<svelte:head>
	<title>{m.organizer_layout_appreciation_vault()}</title>
</svelte:head>

<div class="shell">
	{#if !data.configured}
		<div class="unconfigured">
			<Note tone="marked">
				{m.organizer_layout_this_deployment_has_no_database()}
				<code>SUPABASE_URL</code> and <code>SUPABASE_ANON_KEY</code> and reload.
			</Note>
		</div>
	{/if}

	{@render children()}

	{#if data.signedIn}
		<form class="signout" method="POST" action="/o/signout">
			<button type="submit">Sign out</button>
		</form>
	{/if}
</div>

<style>
	.shell {
		min-height: 100dvh;
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		display: flex;
		flex-direction: column;
	}

	.unconfigured {
		max-width: 34rem;
		margin: 0 auto;
		padding: var(--av-space-xxl) var(--av-layout-screen-padding-x) 0;
		width: 100%;
	}

	code {
		font-family: ui-monospace, monospace;
		font-size: 0.9em;
	}

	.signout {
		margin: 0 auto;
		padding: 0 var(--av-layout-screen-padding-x) var(--av-layout-screen-padding-bottom);
		max-width: 34rem;
		width: 100%;
	}

	.signout button {
		background: none;
		border: none;
		padding: var(--av-space-base) 0;
		cursor: pointer;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-dim);
	}

	.signout button:hover,
	.signout button:focus-visible {
		color: var(--av-colour-ink-muted);
	}
</style>
