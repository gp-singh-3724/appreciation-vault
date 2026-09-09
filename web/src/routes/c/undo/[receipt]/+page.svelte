<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import type { ActionData } from './$types';

	let { form }: { form: ActionData } = $props();
</script>

<svelte:head>
	<title>{m.contribute_undo_heading()}</title>
</svelte:head>

<section class="undo">
	{#if form?.done}
		<!--
			The same sentence whether or not a row matched. `revoke_by_receipt`
			returns a plain boolean instead of raising so that this endpoint is not
			an oracle for guessing receipts, and telling the visitor which it was
			would hand back the oracle the SQL function carefully withheld.
		-->
		<h1>{m.contribute_undo_done()}</h1>
	{:else}
		<h1>{m.contribute_undo_heading()}</h1>
		<p>{m.contribute_undo_note()}</p>
		<form method="POST">
			<button type="submit">{m.contribute_undo_confirm()}</button>
		</form>
	{/if}
</section>

<style>
	h1 {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: var(--av-type-title-size);
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	p {
		margin: var(--av-space-md) 0 0;
		max-inline-size: var(--av-measure-prose);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}

	form {
		margin-block-start: var(--av-space-xl);
	}

	button {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		min-block-size: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-space-xl);
		border: 1px solid var(--av-colour-ink);
		border-radius: var(--av-radius-pill);
		background: transparent;
		color: var(--av-colour-ink);
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		text-wrap: pretty;
		cursor: pointer;
	}

	button:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 3px;
	}
</style>
