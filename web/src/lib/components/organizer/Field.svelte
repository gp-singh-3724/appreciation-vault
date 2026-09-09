<script lang="ts">
	/**
	 * Label, optional hint, control. The label is always visible and always a
	 * real `<label for>` — DESIGN.md §11 makes contributors-who-skew-old a core
	 * audience, and placeholder-as-label fails them first.
	 */
	import type { Snippet } from 'svelte';

	interface Props {
		id: string;
		label: string;
		hint?: string;
		/** Shown under the control, in the accent, and announced to screen readers. */
		problem?: string;
		children: Snippet;
	}

	let { id, label, hint, problem, children }: Props = $props();
</script>

<div class="field">
	<label for={id}>{label}</label>
	{#if hint}<p class="hint" id="{id}-hint">{hint}</p>{/if}
	{@render children()}
	{#if problem}
		<p class="problem" id="{id}-problem">{problem}</p>
	{/if}
</div>

<style>
	.field {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-sm);
	}

	label {
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-muted);
	}

	.hint {
		margin: 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.problem {
		margin: 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-accent-emphasis);
	}

	/*
	 * The controls are passed in as children so they stay ordinary form
	 * elements — a submit with JavaScript off has to work. Styling them from
	 * here needs :global, which is the trade.
	 */
	.field :global(input[type='text']),
	.field :global(input[type='email']),
	.field :global(input[type='date']),
	.field :global(input[type='time']),
	.field :global(select) {
		width: 100%;
		min-height: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-space-lg);
		border-radius: var(--av-radius-input);
		border: 1px solid var(--av-colour-edge);
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		font-family: var(--av-type-prose-input-family);
		font-size: var(--av-type-prose-input-size);
		line-height: var(--av-type-prose-input-line-height);
	}

	.field :global(select) {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
	}

	.field :global(input[type='file']) {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-muted);
	}
</style>
